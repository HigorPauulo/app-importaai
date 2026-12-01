package br.com.importaai.rastreio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class Track17SourceTest {
    @Test
    void importsHistoricalEventsFromAllCarriers() {
        var info = JsonMapper.builder().build().readTree("""
                {"tracking":{"providers":[
                  {"events":[{"description":"Coletado","stage":"PickedUp","time_utc":"2026-11-10T10:00:00Z"}]},
                  {"events":[{"description":"Entregue","stage":"Delivered","location":"Goiânia",
                              "time_iso":"2026-11-27T12:00:00-03:00"},
                             {"description":"Sem data","stage":"Other"}]}
                ]}}
                """);
        var events = Track17Source.history(info);
        assertThat(events).extracting(TrackingSource.Event::stage).containsExactly("POSTED", "DELIVERED");
        assertThat(events.getFirst().occurredAt()).isEqualTo(OffsetDateTime.parse("2026-11-10T10:00:00Z"));
        assertThat(events.getLast().location()).isEqualTo("Goiânia");
    }
}
