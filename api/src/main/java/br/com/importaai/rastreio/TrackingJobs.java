package br.com.importaai.rastreio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Locale;
import java.util.List;

import br.com.importaai.compartilhado.IntegrationRuns;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class TrackingJobs {
    private static final Logger LOG = LoggerFactory.getLogger(TrackingJobs.class);
    private final TrackingDao dao;
    private final IntegrationRuns runs;
    private final TrackingSource source;
    private final TransactionTemplate transaction;

    TrackingJobs(TrackingDao dao, IntegrationRuns runs, ObjectProvider<TrackingSource> source,
                 PlatformTransactionManager manager) {
        this.dao = dao;
        this.runs = runs;
        this.source = source.getIfAvailable();
        this.transaction = new TransactionTemplate(manager);
    }

    @Scheduled(initialDelayString = "${importaai.tracking.initial-delay:5000}",
               fixedDelayString = "${importaai.tracking.interval:1200000}")
    void tracking() {
        if (source == null) return;
        Long run = runs.start("TRACKING", source.provider(), 40);
        if (run == null) return;
        int checked = 0;
        int added = 0;
        int failures = 0;
        try {
            for (TrackingDao.Target target : dao.open()) {
                if (!source.recognizes(target.code())) continue;
                checked++;
                try {
                    List<TrackingSource.Event> events = source.events(target.code(), target.purchasedAt());
                    Integer count = transaction.execute(status -> {
                        if (!dao.lock(target)) return 0;
                        int inserted = 0;
                        for (TrackingSource.Event event : events) {
                            inserted += dao.insert(target.id(), event, fingerprint(event));
                        }
                        dao.checked(target.id());
                        return inserted;
                    });
                    added += count == null ? 0 : count;
                } catch (IOException | RuntimeException error) {
                    failures++;
                    LOG.warn("Falha ao importar eventos de rastreio.");
                }
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            failures++;
        } catch (RuntimeException error) {
            failures++;
            LOG.warn("Falha ao consultar as compras para rastreio.");
        } finally {
            runs.finish(run, checked, added, failures, failures > 0 ? "Falha ao importar eventos." : null);
        }
        alerts();
    }

    @Scheduled(initialDelayString = "${importaai.alerts.initial-delay:10000}",
               fixedDelayString = "${importaai.alerts.interval:60000}")
    void alerts() {
        LocalDate today = LocalDate.now(PurchaseStates.ZONE);
        for (PurchaseStates.Purchase purchase : dao.forAlerts()) {
            for (PurchaseStates.Occurrence occurrence : PurchaseStates.occurrences(purchase, today)) {
                dao.notify(purchase, occurrence);
            }
        }
    }

    @Scheduled(cron = "0 0 3 * * *", zone = "America/Sao_Paulo")
    void trimAlerts() {
        dao.trimAlerts();
    }

    private static String fingerprint(TrackingSource.Event event) {
        try {
            String normalized = event.occurredAt().toInstant() + "|" + event.description().strip().toLowerCase(Locale.ROOT)
                    .replaceAll("\\s+", " ");
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
