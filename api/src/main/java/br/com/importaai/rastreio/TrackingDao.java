package br.com.importaai.rastreio;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class TrackingDao {
    record Target(UUID id, String code, LocalDate purchasedAt) {}

    private static final String STATE_DATA = """
            select p.id, p.user_id, p.promised_date, p.received_at, p.archived_at, p.tax_amount, p.tax_due_date, p.tax_paid_at,
                   e.id as event_id, e.stage, e.occurred_at, activity.id as activity_id, activity.occurred_at as activity_at,
                   handoff.occurred_at as received_in_brazil_at, refusal.occurred_at as import_refused_at
            from purchases p left join lateral (
                select id, stage, occurred_at from tracking_events
                where purchase_id = p.id and stage <> 'OTHER'
                order by occurred_at desc, id desc limit 1
            ) e on true left join lateral (
                select id, occurred_at from tracking_events where purchase_id = p.id
                order by occurred_at desc, id desc limit 1
            ) activity on true left join lateral (
                -- A mesma confirmação pode vir com etapas diferentes de cada transportadora.
                select occurred_at from tracking_events where purchase_id = p.id
                and description ~* '^[[:space:]]*objeto[[:space:]]+recebido[[:space:]]+pelos?[[:space:]]+correios[[:space:]]+do[[:space:]]+brasil([[:space:][:punct:]]|$)'
                order by occurred_at, id limit 1
            ) handoff on true left join lateral (
                select occurred_at from tracking_events where purchase_id = p.id
                and description ~* '^[[:space:]]*importa[çc][ãa]o[[:space:]]+n[ãa]o[[:space:]]+autorizada([[:space:][:punct:]]|$)'
                order by occurred_at desc, id desc limit 1
            ) refusal on true where p.deleted_at is null
            """;

    private final JdbcTemplate jdbc;

    TrackingDao(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<PurchaseStates.Purchase> forSnapshot(long owner) {
        return stateData(" and p.user_id = ?", owner);
    }

    List<PurchaseStates.Purchase> forAlerts() {
        return stateData(" and p.received_at is null and p.archived_at is null");
    }

    private List<PurchaseStates.Purchase> stateData(String condition, Object... parameters) {
        return jdbc.query(STATE_DATA + condition, (rs, row) -> new PurchaseStates.Purchase(
                rs.getObject("id", UUID.class), rs.getLong("user_id"), rs.getObject("promised_date", LocalDate.class),
                rs.getObject("received_at", LocalDate.class), rs.getObject("archived_at", OffsetDateTime.class),
                rs.getBigDecimal("tax_amount"), rs.getObject("tax_due_date", LocalDate.class),
                rs.getObject("tax_paid_at", OffsetDateTime.class), rs.getObject("event_id", Long.class),
                rs.getString("stage"), rs.getObject("occurred_at", OffsetDateTime.class),
                rs.getObject("activity_id", Long.class), rs.getObject("activity_at", OffsetDateTime.class),
                rs.getObject("received_in_brazil_at", OffsetDateTime.class),
                rs.getObject("import_refused_at", OffsetDateTime.class)), parameters);
    }

    List<Target> open() {
        return jdbc.query("""
                select id, tracking_code, purchase_date from purchases p where deleted_at is null and archived_at is null
                and received_at is null and coalesce((select stage from tracking_events
                  where purchase_id = p.id and stage <> 'OTHER' order by occurred_at desc, id desc limit 1), '')
                  not in ('DELIVERED', 'RETURNED')
                order by tracking_checked_at nulls first, id
                """, (rs, row) -> new Target(rs.getObject("id", UUID.class), rs.getString("tracking_code"),
                rs.getObject("purchase_date", LocalDate.class)));
    }

    boolean lock(Target target) {
        return !jdbc.queryForList("""
                select id from purchases where id = ? and tracking_code = ? and purchase_date = ?
                and deleted_at is null and archived_at is null and received_at is null for update
                """, UUID.class, target.id(), target.code(), target.purchasedAt()).isEmpty();
    }

    int insert(UUID id, TrackingSource.Event event, String fingerprint) {
        return jdbc.update("""
                insert into tracking_events (purchase_id, occurred_at, description, location, stage, fingerprint)
                values (?, ?, ?, ?, ?, ?) on conflict (purchase_id, fingerprint) do nothing
                """, id, event.occurredAt(), event.description(), event.location(), event.stage(), fingerprint);
    }

    void checked(UUID id) {
        jdbc.update("update purchases set tracking_checked_at = now() where id = ?", id);
    }

    void notify(PurchaseStates.Purchase purchase, PurchaseStates.Occurrence occurrence) {
        jdbc.update("""
                with occurrence as (
                    insert into notification_occurrences (purchase_id, reason, occurrence_key)
                    select id, ?, ? from purchases
                    where id = ? and deleted_at is null and archived_at is null and received_at is null
                    on conflict do nothing returning purchase_id, reason, occurrence_key
                )
                insert into notifications (user_id, purchase_id, reason, occurrence_key, message)
                select ?, purchase_id, reason, occurrence_key, ? from occurrence
                """, occurrence.reason(), occurrence.key(), purchase.id(), purchase.owner(), occurrence.message());
    }

    void trimAlerts() {
        jdbc.update("""
                delete from notifications n using (
                  select id, row_number() over (partition by user_id order by created_at desc, id desc) as older
                  from notifications where read_at is not null
                ) excess where n.id = excess.id and excess.older > 50
                """);
    }
}
