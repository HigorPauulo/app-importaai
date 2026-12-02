package br.com.importaai.rastreio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class PurchaseStatesTest {
    @Test
    void refusalAlertUsesTheRefusalDateEvenAfterAnotherTrackingEvent() {
        var refusal = OffsetDateTime.parse("2026-11-24T12:00:00Z");
        var purchase = new PurchaseStates.Purchase(UUID.randomUUID(), 1, LocalDate.parse("2026-11-20"),
                null, null, null, null, null, null, null, null, 10L, refusal.plusDays(1), null, refusal);

        assertThat(PurchaseStates.occurrences(purchase, LocalDate.parse("2026-12-01")))
                .singleElement()
                .satisfies(occurrence -> {
                    assertThat(occurrence.reason()).isEqualTo("IMPORT_REFUSED");
                    assertThat(occurrence.key()).isEqualTo("2026-11-24T12:00:00Z");
                });
    }

    @Test
    void unclassifiedUpdateRestartsTheStallCountdownWithoutChangingTheStage() {
        var purchase = new PurchaseStates.Purchase(UUID.randomUUID(), 1, LocalDate.parse("2026-12-03"),
                null, null, null, null, null, 8L, "INTERNATIONAL_TRANSIT",
                OffsetDateTime.parse("2026-10-05T12:00:00Z"), 9L, OffsetDateTime.parse("2026-11-24T12:00:00Z"), null, null);
        var today = LocalDate.parse("2026-12-01");

        var snapshot = PurchaseStates.describe(purchase, today);
        assertThat(snapshot.flags()).doesNotContain("STALLED");
        assertThat(snapshot.lastEventAt()).isEqualTo("2026-11-24T12:00Z");
        assertThat(snapshot.currentStage()).isEqualTo("INTERNATIONAL_TRANSIT");
        assertThat(snapshot.statusSince()).isEqualTo("2026-10-05T12:00Z");
        assertThat(PurchaseStates.describe(purchase, LocalDate.parse("2026-12-08")).flags()).doesNotContain("STALLED");
        assertThat(PurchaseStates.occurrences(purchase, LocalDate.parse("2026-12-09")))
                .contains(new PurchaseStates.Occurrence("STALLED", "9", "A compra está há pelo menos 15 dias sem atualização."));
    }
}
