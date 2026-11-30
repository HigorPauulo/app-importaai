package br.com.importaai.rastreio;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

interface TrackingSource {
    record Event(OffsetDateTime occurredAt, String description, String location, String stage) {}

    boolean recognizes(String code);

    List<Event> events(String code, LocalDate purchaseDate);
}
