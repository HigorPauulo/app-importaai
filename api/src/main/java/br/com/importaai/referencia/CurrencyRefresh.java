package br.com.importaai.referencia;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.Set;

import br.com.importaai.compartilhado.IntegrationRuns;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "importaai.ptax.enabled", matchIfMissing = true)
class CurrencyRefresh {
    private final ReferenceDao dao;
    private final ExchangeRateSource ptax;
    private final ExchangeRateSource awesome;
    private final IntegrationRuns runs;

    CurrencyRefresh(ReferenceDao dao, PtaxSource ptax, AwesomeRateSource awesome, IntegrationRuns runs) {
        this.dao = dao;
        this.ptax = ptax;
        this.awesome = awesome;
        this.runs = runs;
    }

    @Scheduled(initialDelayString = "${importaai.ptax.initial-delay:5000}", fixedDelayString = "${importaai.ptax.interval:3600000}")
    void refresh() {
        Long run = runs.start("EXCHANGE_RATE", "PTAX/AWESOMEAPI", 120);
        if (run == null) {
            return;
        }
        int checked = 0;
        int added = 0;
        int failed = 0;
        String error = null;
        try {
            LocalDate now = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
            Set<ReferenceDao.Target> targets = new LinkedHashSet<>();
            dao.currencies().stream().filter(ReferenceDao.Currency::isActive)
                    .filter(currency -> currency.code().equals("CNY") || !dao.hasRateSince(currency.code(), now))
                    .forEach(currency -> targets.add(new ReferenceDao.Target(currency.code(), now)));
            targets.addAll(dao.missingHistoricalRates(now));
            for (ReferenceDao.Target target : targets) {
                checked++;
                try {
                    boolean yuan = target.currency().equals("CNY");
                    var quote = (yuan ? awesome : ptax).latest(target.currency(), target.date().minusDays(7), target.date());
                    if (quote.isPresent() && dao.saveApiRate(target.currency(), quote.get().date(), quote.get().rate(),
                            yuan && quote.get().date().equals(now))) {
                        added++;
                    }
                } catch (IOException | RuntimeException e) {
                    failed++;
                    error = "Não foi possível obter uma das cotações.";
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            failed++;
            error = "Consulta interrompida.";
        } catch (RuntimeException e) {
            failed++;
            error = "Não foi possível armazenar as cotações.";
        } finally {
            runs.finish(run, checked, added, failed, error);
        }
    }
}
