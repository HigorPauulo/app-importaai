package br.com.importaai;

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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@EnabledIfEnvironmentVariable(named = "IMPORTAAI_E2E_DB", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "importaai.ptax.enabled=false", "importaai.tracking.simulated=false",
        "IMPORTAAI_ADMIN_EMAIL=admin@e2e.importaai.test", "IMPORTAAI_ADMIN_PASSWORD=ImportaAiE2e582"
})
class ImportaAiIntegrationTest {
    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    int port;
    @Autowired
    JsonMapper json;

    @DynamicPropertySource
    static void config(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("IMPORTAAI_E2E_DB"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("IMPORTAAI_E2E_USER", "importaai"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("IMPORTAAI_E2E_PASSWORD", "ci"));
        registry.add("IMPORTAAI_JWT_SECRET", () -> UUID.randomUUID() + "-" + UUID.randomUUID());
    }

    @Test
    void bloqueiaLoginPor15MinutosAposCincoFalhasCT05() throws Exception {
        JsonNode buyer = register("Comprador CT-05");
        String email = buyer.path("user").path("email").asString();

        for (int attempt = 1; attempt <= 5; attempt++) {
            int expectedStatus = attempt == 5 ? 423 : 401;
            JsonNode error = send("POST", "/auth/login", null,
                    Map.of("email", email, "password", "SenhaErrada582"), expectedStatus);
            assertThat(error.path("code").asString()).isEqualTo(attempt == 5 ? "ACCOUNT_LOCKED" : "INVALID_CREDENTIALS");
            if (attempt == 5) {
                assertThat(error.path("retryAfterSeconds").asLong()).isEqualTo(900);
            }
        }

        JsonNode locked = send("POST", "/auth/login", null,
                Map.of("email", email, "password", "ImportaAiE2e582"), 423);
        assertThat(locked.path("code").asString()).isEqualTo("ACCOUNT_LOCKED");
        assertThat(locked.path("retryAfterSeconds").asLong()).isBetween(1L, 900L);
    }

    @Test
    void pedidoDeCompraAlheiaRetornaNotFoundEAdminNaoTemRotaDeComprasCT44() throws Exception {
        String ownerAccess = register("Dono CT-44").path("accessToken").asString();
        String otherAccess = register("Outro CT-44").path("accessToken").asString();
        String adminAccess = send("POST", "/auth/login", null,
                Map.of("email", "admin@e2e.importaai.test", "password", "ImportaAiE2e582"), 200)
                .path("accessToken").asString();

        String store = uuidV7();
        String purchase = uuidV7();
        LocalDate today = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
        Map<String, Object> storeItem = mutation("store", store, 0,
                Map.of("name", "Loja CT-44", "countryCode", "CN"));
        Map<String, Object> purchaseItem = mutation("purchase", purchase, 0, Map.of(
                "storeId", store, "productDescription", "Compra do dono", "trackingCode", "CT4401",
                "purchaseDate", today.toString(), "promisedDate", today.plusDays(10).toString(),
                "amount", "100.00", "currency", "USD"));
        send("POST", "/sync/push", ownerAccess, Map.of("items", List.of(purchaseItem, storeItem)), 200);

        JsonNode denied = send("POST", "/sync/push", otherAccess, Map.of("items",
                List.of(mutation("purchase", purchase, 1, Map.of("notes", "acesso indevido")))), 200);
        assertThat(denied.path("results").get(0).path("error").path("code").asString()).isEqualTo("NOT_FOUND");
        assertThat(send("GET", "/sync/pull", otherAccess, null, 200).path("purchases").size()).isZero();

        HttpRequest adminRoute = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/admin/purchases"))
                .header("Authorization", "Bearer " + adminAccess).GET().build();
        assertThat(http.send(adminRoute, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
    }

    @Test
    void synchronizesOfflineChangesWithoutDuplicatesAndIsolatesAccounts() throws Exception {
        JsonNode buyer = register("Comprador A");
        String access = buyer.path("accessToken").asString();
        String otherAccess = register("Comprador B").path("accessToken").asString();
        String adminAccess = send("POST", "/auth/login", null,
                Map.of("email", "admin@e2e.importaai.test", "password", "ImportaAiE2e582"), 200).path("accessToken").asString();
        assertThat(send("GET", "/sync/pull", adminAccess, null, 403).path("code").asString()).isEqualTo("FORBIDDEN");
        send("GET", "/admin/users", access, null, 403);
        // Erro que o Spring trata pela rota /error precisa manter o status original, e não virar 403.
        send("POST", "/admin/users/nao-numerico/block", adminAccess, null, 400);

        String store = uuidV7();
        String purchase = uuidV7();
        LocalDate today = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
        Map<String, Object> storeItem = mutation("store", store, 0, Map.of("name", "Loja de teste", "countryCode", "CN"));
        Map<String, Object> purchaseItem = mutation("purchase", purchase, 0, Map.of(
                "storeId", store, "productDescription", "Fone", "trackingCode", "IMPORTAAI01",
                "purchaseDate", today.toString(), "promisedDate", today.plusDays(10).toString(),
                "amount", "180.00", "currency", "CNY"));
        Map<String, Object> batch = Map.of("items", List.of(purchaseItem, storeItem));
        for (int attempt = 0; attempt < 2; attempt++) {
            JsonNode results = send("POST", "/sync/push", access, batch, 200).path("results");
            assertThat(results.size()).isEqualTo(2);
            assertThat(results.get(0).path("status").asString()).isEqualTo("accepted");
            assertThat(results.get(1).path("version").asInt()).isEqualTo(1);
        }

        JsonNode snapshot = send("GET", "/sync/pull", access, null, 200);
        assertThat(snapshot.path("reset").asBoolean()).isTrue();
        assertThat(snapshot.path("purchases").size()).isEqualTo(1);
        assertThat(snapshot.path("purchases").get(0).path("amount").asString()).isEqualTo("180.00");
        assertThat(snapshot.path("purchaseStates").get(0).path("status").asString()).isEqualTo("AWAITING_POSTING");
        assertThat(send("GET", "/sync/pull", otherAccess, null, 200).path("purchases").size()).isZero();
        JsonNode unauthorizedChange = send("POST", "/sync/push", otherAccess, Map.of("items",
                List.of(mutation("purchase", purchase, 1, Map.of("notes", "isolamento")))), 200);
        assertThat(unauthorizedChange.path("results").get(0).path("error").path("code").asString()).isEqualTo("NOT_FOUND");

        JsonNode edited = send("POST", "/sync/push", access,
                Map.of("items", List.of(mutation("purchase", purchase, 1, Map.of("notes", "Aparelho A")))), 200);
        assertThat(edited.path("results").get(0).path("version").asInt()).isEqualTo(2);
        JsonNode conflict = send("POST", "/sync/push", access,
                Map.of("items", List.of(mutation("purchase", purchase, 1, Map.of("notes", "Aparelho B")))), 200);
        assertThat(conflict.path("results").get(0).path("error").path("code").asString()).isEqualTo("SYNC_CONFLICT");
        String cursor = snapshot.path("cursor").asString();
        JsonNode delta = send("GET", "/sync/pull?cursor=" + cursor, access, null, 200);
        assertThat(delta.path("reset").asBoolean()).isFalse();
        assertThat(delta.path("purchases").get(0).path("notes").asString()).isEqualTo("Aparelho A");

        String refresh = buyer.path("refreshToken").asString();
        JsonNode renewed = send("POST", "/auth/refresh", null, Map.of("refreshToken", refresh), 200);
        send("POST", "/auth/refresh", null, Map.of("refreshToken", refresh), 410);
        send("POST", "/auth/refresh", null, Map.of("refreshToken", renewed.path("refreshToken").asString()), 410);
        send("DELETE", "/me", access, null, 204);
        send("DELETE", "/me", otherAccess, null, 204);
    }

    private JsonNode register(String name) throws Exception {
        return send("POST", "/auth/register", null, Map.of(
                "name", name, "email", UUID.randomUUID() + "@e2e.importaai.test", "password", "ImportaAiE2e582"), 201);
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
        return status == 204 ? null : json.readTree(result.body());
    }

    private static Map<String, Object> mutation(String entity, String id, int version, Map<String, Object> data) {
        return Map.of("entity", entity, "op", "upsert", "id", id, "mutationId", uuidV7(), "baseVersion", version, "data", data);
    }

    private static String uuidV7() {
        UUID random = UUID.randomUUID();
        long first = System.currentTimeMillis() << 16 | 0x7000 | random.getMostSignificantBits() & 0xfff;
        return new UUID(first, random.getLeastSignificantBits()).toString();
    }
}
