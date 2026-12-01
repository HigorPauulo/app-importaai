package br.com.importaai.rastreio;

import java.io.IOException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

interface TrackingSource {
    record Event(OffsetDateTime occurredAt, String description, String location, String stage) {}

    boolean recognizes(String code);

    default String provider() {
        return "SIMULATED";
    }

    List<Event> events(String code, LocalDate purchaseDate) throws IOException, InterruptedException;
}
