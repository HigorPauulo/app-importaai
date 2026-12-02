package br.com.importaai.rastreio;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

@Service
public class PurchaseStates {
    static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    public record Snapshot(UUID purchaseId, String status, List<String> flags, String currentStage, String lastEventAt,
                           String computedAt, String statusSince, String claimWindowEndsOn) {}
    record Purchase(UUID id, long owner, LocalDate deadline, LocalDate receivedAt, OffsetDateTime archivedAt,
                    BigDecimal tax, LocalDate taxDue, OffsetDateTime taxPaid, Long eventId, String stage,
                    OffsetDateTime eventAt, Long activityId, OffsetDateTime activityAt, OffsetDateTime receivedInBrazilAt,
                    OffsetDateTime importRefusedAt) {}
    record Occurrence(String reason, String key, String message) {}

    private final TrackingDao dao;

    PurchaseStates(TrackingDao dao) {
        this.dao = dao;
    }

    public List<Snapshot> snapshots(long owner) {
        LocalDate today = LocalDate.now(ZONE);
        return dao.forSnapshot(owner).stream().map(purchase -> describe(purchase, today)).toList();
    }

    static Snapshot describe(Purchase purchase, LocalDate today) {
        String stage = purchase.stage();
        String status = purchase.receivedAt() != null ? "DELIVERED" : switch (stage == null ? "" : stage) {
            case "DELIVERED" -> "DELIVERED";
            case "RETURNED" -> "RETURNED";
            default -> {
                if (purchase.importRefusedAt() != null) yield "IMPORT_REFUSED";
                if (purchase.receivedInBrazilAt() != null) yield "IN_BRAZIL";
                yield stage == null ? "AWAITING_POSTING" : "INTERNATIONAL_TRANSIT";
            }
        };
        List<String> flags = new ArrayList<>();
        LocalDate claimEnd = purchase.deadline().plusDays(30);
        String eventAt = purchase.eventAt() == null ? null : purchase.eventAt().toString();
        String activityAt = purchase.activityAt() == null ? null : purchase.activityAt().toString();
        String statusSince = switch (status) {
            case "IN_BRAZIL" -> purchase.receivedInBrazilAt().toString();
            case "IMPORT_REFUSED" -> purchase.importRefusedAt().toString();
            case "DELIVERED" -> purchase.receivedAt() == null ? eventAt : purchase.receivedAt().toString();
            default -> eventAt;
        };
        if (!status.equals("DELIVERED") && !status.equals("RETURNED") && !status.equals("IMPORT_REFUSED")) {
            if (purchase.tax() == null && "AWAITING_PAYMENT".equals(stage)) {
                flags.add("TAX_TO_REGISTER");
            } else if (purchase.tax() != null && purchase.taxPaid() == null && purchase.taxDue() != null) {
                flags.add(today.isAfter(purchase.taxDue()) ? "TAX_OVERDUE" : "TAX_PENDING");
            }
            if (today.isAfter(purchase.deadline())) {
                flags.add("DELAYED");
            }
            if (("INTERNATIONAL_TRANSIT".equals(status) || "IN_BRAZIL".equals(status))
                    && purchase.activityAt() != null && ChronoUnit.DAYS.between(
                    purchase.activityAt().atZoneSameInstant(ZONE).toLocalDate(), today) >= 15) {
                flags.add("STALLED");
            }
            if (today.isAfter(claimEnd)) {
                flags.add("CLAIM_WINDOW_CLOSED");
            } else if (!today.isBefore(claimEnd.minusDays(3))) {
                flags.add("CLAIM_WINDOW_CLOSING");
            }
        }
        return new Snapshot(purchase.id(), status, flags, stage, activityAt, Instant.now().toString(), statusSince, claimEnd.toString());
    }

    static List<Occurrence> occurrences(Purchase purchase, LocalDate today) {
        Snapshot state = describe(purchase, today);
        if (state.status().equals("IMPORT_REFUSED")) {
            return List.of(new Occurrence("IMPORT_REFUSED", purchase.importRefusedAt().toInstant().toString(),
                    "A importação desta encomenda não foi autorizada. Consulte o rastreio para ver a atualização da transportadora."));
        }
        List<Occurrence> results = new ArrayList<>();
        for (String flag : state.flags()) {
            switch (flag) {
                case "TAX_TO_REGISTER" -> results.add(new Occurrence("TAX_DETECTED", purchase.eventId().toString(),
                        "Sua compra foi taxada. Registre o valor e o vencimento."));
                case "TAX_OVERDUE" -> results.add(new Occurrence(flag, purchase.taxDue().toString(),
                        "A taxa desta compra passou do vencimento."));
                case "DELAYED" -> results.add(new Occurrence(flag, purchase.deadline().toString(),
                        "A compra passou do prazo prometido."));
                case "STALLED" -> results.add(new Occurrence(flag, purchase.activityId().toString(),
                        "A compra está há pelo menos 15 dias sem atualização."));
                case "CLAIM_WINDOW_CLOSING" -> results.add(new Occurrence("CLAIM_WINDOW", state.claimWindowEndsOn(),
                        "A janela de reclamação desta compra está perto de fechar."));
                default -> { }
            }
        }
        return results;
    }
}
