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
import org.springframework.jdbc.core.JdbcTemplate;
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
    @Autowired
    JdbcTemplate jdbc;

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
                "storeId", store, "productDescription", "Compra do dono", "trackingCode", "CT44000001",
                "purchaseDate", today.toString(), "promisedDate", today.plusDays(10).toString(),
                "amount", "100.00", "currency", "USD"));
        JsonNode ownerResults = send("POST", "/sync/push", ownerAccess,
                Map.of("items", List.of(purchaseItem, storeItem)), 200).path("results");
        assertThat(ownerResults.size()).isEqualTo(2);
        assertThat(ownerResults.get(0).path("status").asString()).isEqualTo("accepted");
        assertThat(ownerResults.get(1).path("status").asString()).isEqualTo("accepted");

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

    @Test
    void switchesToDomesticTransitOnlyAfterCorreiosReceivesTheParcel() throws Exception {
        String token = register("Comprador de rastreio").path("accessToken").asString();
        String store = uuidV7();
        String purchase = uuidV7();
        LocalDate today = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
        try {
            send("POST", "/sync/push", token, Map.of("items", List.of(
                    mutation("store", store, 0, Map.of("name", "Loja de rastreio")),
                    mutation("purchase", purchase, 0, Map.of("storeId", store, "productDescription", "Fone",
                            "trackingCode", "IMPORTAAI24", "purchaseDate", today.toString(),
                            "promisedDate", today.plusDays(10).toString(), "amount", "180.00", "currency", "CNY")))), 200);
            trackingEvent(purchase, "ARRIVED_BRAZIL", "Chegou ao Brasil", 1);
            assertThat(purchaseStatus(token)).isEqualTo("INTERNATIONAL_TRANSIT");
            trackingEvent(purchase, "OTHER", "Objeto recebido pelos Correios do Brasil", 2);
            assertThat(purchaseStatus(token)).isEqualTo("IN_BRAZIL");
            trackingEvent(purchase, "INTERNATIONAL_TRANSIT", "Atualização do parceiro internacional", 3);
            assertThat(purchaseStatus(token)).isEqualTo("IN_BRAZIL");
            trackingEvent(purchase, "OTHER", "Importação nao autorizada", 4);
            assertThat(purchaseStatus(token)).isEqualTo("IMPORT_REFUSED");
            trackingEvent(purchase, "OTHER", "Objeto encaminhado para devolução", 5);
            assertThat(purchaseStatus(token)).isEqualTo("IMPORT_REFUSED");
            trackingEvent(purchase, "DELIVERED", "Objeto entregue", 6);
            assertThat(purchaseStatus(token)).isEqualTo("DELIVERED");
        } finally {
            send("DELETE", "/me", token, null, 204);
        }
    }

    private void trackingEvent(String purchase, String stage, String description, int order) {
        jdbc.update("""
                insert into tracking_events (purchase_id, occurred_at, stage, description, fingerprint)
                values (?, now() - interval '1 hour' + (? * interval '1 minute'), ?, ?, ?)
                """, UUID.fromString(purchase), order, stage, description, "%064d".formatted(order));
    }

    private String purchaseStatus(String token) throws Exception {
        return send("GET", "/sync/pull", token, null, 200).path("purchaseStates").get(0).path("status").asString();
    }

    @Test
    void reappliesEditedPurchaseAfterLostResponseWithoutOverwritingAnotherDevice() throws Exception {
        String access = register("Comprador CT-63").path("accessToken").asString();
        String store = uuidV7();
        String id = uuidV7();
        var date = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
        var create = mutation("purchase", id, 0, Map.of("productDescription", "Fone", "storeId", store,
                "trackingCode", "IMPORTAAI63", "purchaseDate", date.toString(),
                "promisedDate", date.plusDays(1).toString(), "amount", "18.0", "currency", "CNY"));
        try {
            send("POST", "/sync/push", access, Map.of("items", List.of(
                    mutation("store", store, 0, Map.of("name", "CT-63")), create)), 200);
            var retry = new java.util.HashMap<>(create);
            retry.put("data", Map.of("notes", "Primeira edição offline", "amount", "18.00"));
            for (int attempt = 0; attempt < 2; attempt++) {
                JsonNode result = pushOne(access, retry);
                assertThat(result.path("status").asString()).isEqualTo("accepted");
                assertThat(result.path("version").asInt()).isEqualTo(2);
            }
            JsonNode purchase = send("GET", "/sync/pull", access, null, 200).path("purchases").get(0);
            assertThat(purchase.path("notes").asString()).isEqualTo("Primeira edição offline");

            var otherDevice = mutation("purchase", id, 2, Map.of("notes", "Edição em outro aparelho"));
            assertThat(pushOne(access, otherDevice).path("version").asInt()).isEqualTo(3);
            JsonNode conflict = pushOne(access, retry);
            assertThat(conflict.path("error").path("code").asString()).isEqualTo("SYNC_CONFLICT");
            assertThat(conflict.path("current").path("notes").asString()).isEqualTo("Edição em outro aparelho");
        } finally {
            send("DELETE", "/me", access, null, 204);
        }
    }

    private JsonNode pushOne(String access, Map<String, Object> item) throws Exception {
        return send("POST", "/sync/push", access, Map.of("items", List.of(item)), 200).path("results").get(0);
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

    @Test
    void reusesTrackingCodeAndRetriesStoreDeletionAfterMovingItsLastPurchase() throws Exception {
        String token = register("Comprador CT-64").path("accessToken").asString();
        String oldStore = uuidV7();
        String newStore = uuidV7();
        String original = uuidV7();
        String replacement = uuidV7();
        var today = LocalDate.now(ZoneId.of("America/Sao_Paulo"));
        var data = Map.<String, Object>of("storeId", oldStore, "trackingCode", "IMPORTAAI64",
                "productDescription", "Fone", "currency", "CNY", "amount", "15.00",
                "purchaseDate", today.toString(), "promisedDate", today.plusDays(2).toString());
        try {
            var setup = List.of(mutation("store", oldStore, 0, Map.of("name", "Origem")),
                    mutation("store", newStore, 0, Map.of("name", "Destino")), mutation("purchase", original, 0, data));
            assertAccepted(token, setup);
            var replace = List.of(mutation("purchase", replacement, 0, data), deletion("purchase", original, 1));
            assertAccepted(token, replace);
            assertAccepted(token, replace);

            var deleteStore = deletion("store", oldStore, 1);
            JsonNode blocked = send("POST", "/sync/push", token, Map.of("items", List.of(deleteStore)), 200);
            assertThat(blocked.path("results").get(0).path("error").path("code").asString()).isEqualTo("STORE_IN_USE");
            assertAccepted(token, List.of(deleteStore, mutation("purchase", replacement, 1, Map.of("storeId", newStore))));
            JsonNode snapshot = send("GET", "/sync/pull", token, null, 200);
            assertThat(snapshot.path("stores").size()).isEqualTo(1);
            assertThat(snapshot.path("purchases").size()).isEqualTo(1);
            JsonNode remaining = snapshot.path("purchases").get(0);
            assertThat(remaining.path("id").asString()).isEqualTo(replacement);
            assertThat(remaining.path("storeId").asString()).isEqualTo(newStore);
            assertThat(remaining.path("trackingCode").asString()).isEqualTo("IMPORTAAI64");
        } finally {
            send("DELETE", "/me", token, null, 204);
        }
    }

    private void assertAccepted(String token, List<Map<String, Object>> items) throws Exception {
        JsonNode results = send("POST", "/sync/push", token, Map.of("items", items), 200).path("results");
        assertThat(results.size()).isEqualTo(items.size());
        for (var result : results) {
            assertThat(result.path("status").asString()).as(result.toString()).isEqualTo("accepted");
        }
    }

    private static Map<String, Object> deletion(String entity, String id, int version) {
        return Map.of("entity", entity, "op", "delete", "id", id, "mutationId", uuidV7(), "baseVersion", version);
    }
}
