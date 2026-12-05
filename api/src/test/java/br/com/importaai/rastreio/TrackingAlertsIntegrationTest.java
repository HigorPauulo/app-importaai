package br.com.importaai.rastreio;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@EnabledIfEnvironmentVariable(named = "IMPORTAAI_E2E_DB", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "importaai.ptax.enabled=false", "importaai.tracking.simulated=false",
        "importaai.tracking.initial-delay=3600000", "importaai.alerts.initial-delay=3600000",
        "IMPORTAAI_ADMIN_EMAIL=admin@e2e.importaai.test", "IMPORTAAI_ADMIN_PASSWORD=ImportaAiE2e582"
})
class TrackingAlertsIntegrationTest {
    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    int port;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TrackingJobs jobs;

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("IMPORTAAI_E2E_DB"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("IMPORTAAI_E2E_USER", "importaai"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("IMPORTAAI_E2E_PASSWORD", "ci"));
        registry.add("IMPORTAAI_JWT_SECRET", () -> UUID.randomUUID() + "-" + UUID.randomUUID());
    }

    @Test
    void reavaliarMesmoAtrasoNaoDuplicaAlertaCT35() throws Exception {
        String access = register().path("accessToken").asString();
        String store = uuidV7();
        String purchase = uuidV7();
        LocalDate today = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
        Map<String, Object> storeItem = mutation("store", store, 0,
                Map.of("name", "Loja CT-35", "countryCode", "CN"));
        Map<String, Object> purchaseItem = mutation("purchase", purchase, 0, Map.of(
                "storeId", store, "productDescription", "Compra atrasada", "trackingCode", "CT35000001",
                "purchaseDate", today.minusDays(20).toString(), "promisedDate", today.minusDays(1).toString(),
                "amount", "100.00", "currency", "USD"));
        JsonNode pushResults = send("POST", "/sync/push", access,
                Map.of("items", List.of(purchaseItem, storeItem)), 200).path("results");
        assertThat(pushResults.size()).isEqualTo(2);
        assertThat(pushResults.get(0).path("status").asString()).isEqualTo("accepted");
        assertThat(pushResults.get(1).path("status").asString()).isEqualTo("accepted");

        jobs.alerts();
        jobs.alerts();
        jobs.alerts();
        assertThat(notificationCount(purchase)).isEqualTo(1);

        UUID purchaseId = UUID.fromString(purchase);
        assertThat(jdbc.update("update notifications set read_at = now() where purchase_id = ? and reason = 'DELAYED'",
                purchaseId)).isEqualTo(1);
        assertThat(jdbc.update("update purchases set promised_date = ? where id = ?",
                today.minusDays(2), purchaseId)).isEqualTo(1);

        jobs.alerts();
        assertThat(notificationCount(purchase)).isEqualTo(2);
        assertThat(unreadNotificationCount(purchase)).isEqualTo(1);
    }

    private JsonNode register() throws Exception {
        return send("POST", "/auth/register", null, Map.of(
                "name", "Comprador CT-35", "email", UUID.randomUUID() + "@e2e.importaai.test",
                "password", "ImportaAiE2e582"), 201);
    }

    private JsonNode send(String method, String path, String token, Object body, int status) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + path));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json");
            request.method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        }
        HttpResponse<String> result = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as("%s %s", method, path).isEqualTo(status);
        return json.readTree(result.body());
    }

    private int notificationCount(String purchase) {
        return jdbc.queryForObject("select count(*) from notifications where purchase_id = ?", Integer.class,
                UUID.fromString(purchase));
    }

    private int unreadNotificationCount(String purchase) {
        return jdbc.queryForObject("select count(*) from notifications where purchase_id = ? and read_at is null",
                Integer.class, UUID.fromString(purchase));
    }

    private static Map<String, Object> mutation(String entity, String id, int version, Map<String, Object> data) {
        return Map.of("entity", entity, "op", "upsert", "id", id, "mutationId", uuidV7(),
                "baseVersion", version, "data", data);
    }

    private static String uuidV7() {
        UUID random = UUID.randomUUID();
        long first = System.currentTimeMillis() << 16 | 0x7000 | random.getMostSignificantBits() & 0xfff;
        return new UUID(first, random.getLeastSignificantBits()).toString();
    }
}
