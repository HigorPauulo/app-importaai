package br.com.importaai.referencia;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ReferenceDao {
    public record Currency(String code, String name, int minorUnits, boolean isActive) {}
    public record Rate(String currency, String rateDate, String source, String rate, String fetchedAt) {}
    public record Tax(long id, String validFrom, String thresholdUsd, String rateUpToThreshold,
                      String rateAboveThreshold, String deductionUsd, String icmsRate) {}
    record Target(String currency, LocalDate date) {}

    private final JdbcTemplate jdbc;

    ReferenceDao(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Currency> currencies() {
        return jdbc.query("select * from currencies order by code", (rs, row) ->
                new Currency(rs.getString("code"), rs.getString("name"), rs.getInt("minor_units"), rs.getBoolean("is_active")));
    }

    public boolean currencyExists(String code) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from currencies where code = ? and is_active)",
                Boolean.class, code));
    }

    public List<Rate> rates(String cursor) {
        String filter = cursor == null ? "" : " where change_xid >= cast(? as xid8)";
        return jdbc.query("select * from exchange_rates" + filter + " order by rate_date desc, currency, source", (rs, row) ->
                new Rate(rs.getString("currency"), rs.getString("rate_date"), rs.getString("source"),
                        rs.getBigDecimal("rate").toPlainString(), rs.getObject("fetched_at", OffsetDateTime.class).toString()),
                cursor == null ? new Object[0] : new Object[]{cursor});
    }

    public List<Tax> taxParameters(String cursor) {
        String filter = cursor == null ? "" : " where change_xid >= cast(? as xid8)";
        return jdbc.query("select * from tax_parameters" + filter + " order by valid_from desc", (rs, row) ->
                new Tax(rs.getLong("id"), rs.getString("valid_from"), rs.getBigDecimal("threshold_usd").toPlainString(),
                        rs.getBigDecimal("rate_up_to_threshold").toPlainString(), rs.getBigDecimal("rate_above_threshold").toPlainString(),
                        rs.getBigDecimal("deduction_usd").toPlainString(), rs.getBigDecimal("icms_rate").toPlainString()),
                cursor == null ? new Object[0] : new Object[]{cursor});
    }

    public void saveManualRate(long admin, String currency, LocalDate date, BigDecimal rate) {
        jdbc.update("""
                insert into exchange_rates (currency, rate_date, rate, source, created_by)
                values (?, ?, ?, 'MANUAL', ?)
                on conflict (currency, rate_date, source) do update
                    set rate = excluded.rate, created_by = excluded.created_by, fetched_at = now()
                """, currency, date, rate, admin);
    }

    boolean saveApiRate(String currency, LocalDate date, BigDecimal rate, boolean updateExisting) {
        return jdbc.update("""
                insert into exchange_rates (currency, rate_date, rate, source) values (?, ?, ?, 'API')
                on conflict (currency, rate_date, source) do update set rate = excluded.rate, fetched_at = now()
                where ? and exchange_rates.rate is distinct from excluded.rate
                """, currency, date, rate.setScale(6, java.math.RoundingMode.HALF_UP), updateExisting) > 0;
    }

    public boolean publishTax(long admin, LocalDate date, BigDecimal threshold, BigDecimal lower,
                              BigDecimal upper, BigDecimal deduction, BigDecimal icms) {
        return jdbc.update("""
                insert into tax_parameters
                    (valid_from, threshold_usd, rate_up_to_threshold, rate_above_threshold, deduction_usd, icms_rate, created_by)
                values (?, ?, ?, ?, ?, ?, ?) on conflict (valid_from) do nothing
                """, date, threshold, lower, upper, deduction, icms, admin) > 0;
    }

    List<Target> missingHistoricalRates(LocalDate today) {
        return jdbc.query("""
                select distinct p.currency, p.purchase_date from purchases p
                where p.deleted_at is null and p.purchase_date < ?
                  and extract(isodow from p.purchase_date) <= 5
                  and not exists (select 1 from exchange_rates e where e.currency = p.currency and e.rate_date = p.purchase_date)
                order by p.purchase_date desc limit 12
                """, (rs, row) -> new Target(rs.getString(1), rs.getObject(2, LocalDate.class)), today);
    }

    boolean hasRateSince(String currency, LocalDate date) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from exchange_rates where currency = ? and rate_date >= ? and source = 'API')
                """, Boolean.class, currency, date));
    }
}
