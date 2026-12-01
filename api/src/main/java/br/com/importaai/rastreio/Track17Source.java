package br.com.importaai.rastreio;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
@Primary
@ConditionalOnProperty(name = "importaai.tracking.provider", havingValue = "17track")
class Track17Source implements TrackingSource {
    private static final String BASE = "https://api.17track.net/track/v2.4/";
    private static final int NOT_REGISTERED = -18019902;
    private static final int ALREADY_REGISTERED = -18019901;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final JsonMapper json;
    private final String key;

    Track17Source(JsonMapper json, @Value("${importaai.tracking.track17.api-key}") String key) {
        if (key.isBlank()) {
            throw new IllegalStateException("Defina IMPORTAAI_TRACKING_17TRACK_API_KEY.");
        }
        this.json = json;
        this.key = key.strip();
    }

    @Override
    public String provider() {
        return "17TRACK";
    }

    @Override
    public boolean recognizes(String code) {
        return code.matches("[A-Z0-9]{8,40}") && !code.matches("IMPORTAAI0[123]");
    }

    @Override
    public List<Event> events(String code, LocalDate purchaseDate) throws IOException, InterruptedException {
        JsonNode result = call("gettrackinfo", code);
        if (rejection(result) == NOT_REGISTERED) {
            JsonNode registration = call("register", code);
            if (registration.path("accepted").isEmpty() && rejection(registration) != ALREADY_REGISTERED) {
                throw new IOException("17TRACK recusou o registro: " + rejection(registration));
            }
            // O provedor passa a buscar o histórico após o registro. A próxima rodada lê o resultado.
            return List.of();
        }
        if (result.path("accepted").isEmpty()) {
            throw new IOException("17TRACK recusou a consulta: " + rejection(result));
        }
        return history(result.path("accepted").get(0).path("track_info"));
    }

    private JsonNode call(String operation, String code) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create(BASE + operation)).timeout(Duration.ofSeconds(15))
                .header("17token", key)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(List.of(Map.of("number", code)))))
                .build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("17TRACK retornou HTTP " + response.statusCode());
        }
        JsonNode body = json.readTree(response.body());
        if (body.path("code").asInt(-1) != 0 || !body.path("data").isObject()) {
            throw new IOException("17TRACK retornou código " + body.path("code").asInt(-1));
        }
        return body.path("data");
    }

    private static int rejection(JsonNode result) {
        return result.path("rejected").path(0).path("error").path("code").asInt();
    }

    static List<Event> history(JsonNode trackingInfo) {
        List<Event> history = new ArrayList<>();
        for (JsonNode provider : trackingInfo.path("tracking").path("providers")) {
            for (JsonNode item : provider.path("events")) {
                String description = item.path("description").asString("").strip();
                if (description.isBlank()) continue;
                OffsetDateTime time = timestamp(item);
                if (time != null) {
                    String location = item.path("location").asString("").strip();
                    history.add(new Event(time, clip(description, 255),
                            location.isEmpty() ? null : clip(location, 120), stage(item)));
                }
            }
        }
        return history;
    }

    private static OffsetDateTime timestamp(JsonNode item) {
        String utc = item.path("time_utc").asString("");
        String local = item.path("time_iso").asString("");
        try {
            if (!utc.isBlank()) return OffsetDateTime.parse(utc);
            if (local.length() == 10) {
                return LocalDate.parse(local).atStartOfDay(PurchaseStates.ZONE).toOffsetDateTime();
            }
            try {
                return OffsetDateTime.parse(local);
            } catch (DateTimeParseException ignored) {
                return LocalDateTime.parse(local).atZone(PurchaseStates.ZONE).toOffsetDateTime();
            }
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private static String clip(String value, int limit) {
        return value.substring(0, value.offsetByCodePoints(0, Math.min(limit, value.codePointCount(0, value.length()))));
    }

    private static String stage(JsonNode item) {
        String country = item.path("address").path("country").asString("");
        return switch (item.path("stage").asString("")) {
            case "PickedUp" -> "POSTED";
            case "Departure" -> "BR".equals(country) ? "DOMESTIC_TRANSIT" : "ORIGIN_DEPARTURE";
            case "Arrival" -> "BR".equals(country) ? "ARRIVED_BRAZIL" : "INTERNATIONAL_TRANSIT";
            case "InTransit" -> "BR".equals(country) ? "DOMESTIC_TRANSIT" : "INTERNATIONAL_TRANSIT";
            case "OutForDelivery" -> "OUT_FOR_DELIVERY";
            case "Delivered" -> "DELIVERED";
            case "Returned" -> "RETURNED";
            default -> "OTHER";
        };
    }
}
