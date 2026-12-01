package br.com.importaai.sincronizacao;

import static br.com.importaai.sincronizacao.SyncEntity.*;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import br.com.importaai.compartilhado.ApiError;
import br.com.importaai.rastreio.PurchaseStates;
import br.com.importaai.referencia.ReferenceDao;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class SyncService {
    record Item(String entity, String op, String id, String mutationId, Integer baseVersion, Map<String, Object> data) {}
    record Push(List<Item> items, List<Long> readNotifications) {}
    record Result(String id, String entity, String mutationId, String status, Integer version,
                  Map<String, Object> error, Map<String, Object> current) {}

    private static final Set<String> CONCLUDED_FIELDS = Set.of("storeId", "trackingCode", "purchaseDate",
            "promisedDate", "amount", "shippingAmount", "currency", "receivedAt");
    private final SyncDao dao;
    private final ReferenceDao reference;
    private final PurchaseStates purchaseStates;
    private final TransactionTemplate transaction;

    SyncService(SyncDao dao, ReferenceDao reference, PurchaseStates purchaseStates, PlatformTransactionManager manager) {
        this.dao = dao;
        this.reference = reference;
        this.purchaseStates = purchaseStates;
        this.transaction = new TransactionTemplate(manager);
    }

    Map<String, Object> push(long user, Push push) {
        List<Item> items = push.items() == null ? List.of() : push.items();
        List<Long> reads = push.readNotifications() == null ? List.of() : push.readNotifications();
        if (items.size() > 200 || reads.size() > 200 || items.stream().anyMatch(Objects::isNull)
                || reads.stream().anyMatch(id -> id == null || id < 1)) {
            throw ApiError.invalid("items", "Envie até 200 alterações e 200 leituras válidas por lote.");
        }
        if (!dao.ownerExists(user)) {
            throw ApiError.notFound();
        }
        List<Item> sorted = new ArrayList<>(items);
        sorted.sort(Comparator.comparingInt(SyncService::priority));
        List<Result> results = new ArrayList<>();
        List<Integer> deferred = new ArrayList<>();
        for (Item item : sorted) {
            Result result = process(user, item);
            if ("delete".equals(item.op()) && result.error() != null
                    && ("STORE_IN_USE".equals(result.error().get("code")) || "GROUP_IN_USE".equals(result.error().get("code")))) {
                deferred.add(results.size());
            }
            results.add(result);
        }
        // Uma edição no mesmo lote pode ter movido o último filho para outro pai.
        for (int index : deferred) {
            results.set(index, process(user, sorted.get(index)));
        }
        if (!reads.isEmpty()) {
            dao.markRead(user, reads);
        }
        return Map.of("results", results);
    }

    private Result process(long user, Item item) {
        try {
            return transaction.execute(status -> apply(user, item));
        } catch (ApiError error) {
            return reject(item, error, null);
        } catch (DataIntegrityViolationException error) {
            return reject(item, constraintError(error), null);
        }
    }

    private Result apply(long user, Item item) {
        SyncEntity entity = SyncEntity.parse(item.entity());
        UUID id = uuid(item.id(), "id");
        UUID mutation = uuid(item.mutationId(), "mutationId");
        boolean delete = "delete".equals(item.op());
        if ((!delete && !"upsert".equals(item.op())) || item.baseVersion() == null || item.baseVersion() < 0) {
            throw ApiError.invalid("op", "Operação ou versão inválida.");
        }
        // Serializa as verificações de referências de um comprador com as escritas concorrentes do mesmo acervo.
        if (!dao.lockOwner(user)) {
            throw ApiError.notFound();
        }
        SyncDao.Stored current = dao.find(entity, user, id);
        if (current == null) {
            if (item.baseVersion() != 0) {
                throw ApiError.notFound();
            }
            if (delete) {
                return accept(item, 0);
            }
            var fields = fields(entity, item.data(), true);
            validate(user, entity, id, Map.of(), fields);
            Integer version = dao.insert(entity, user, id, mutation, fields);
            if (version == null) {
                throw ApiError.notFound();
            }
            return accept(item, version);
        }
        boolean retry = mutation.equals(current.mutation());
        if (current.data().get("deletedAt") != null) {
            if (retry && delete) {
                return accept(item, current.version());
            }
            throw ApiError.notFound();
        }
        if (!retry && current.version() != item.baseVersion()) {
            return reject(item, new ApiError(409, "SYNC_CONFLICT", "Alterado em outro aparelho."), current.data());
        }

        Map<Field, Object> changes = delete ? Map.of() : fields(entity, item.data(), false);
        if (delete) {
            validateDelete(user, entity, id);
        } else {
            if (retry && dao.matches(entity, user, id, changes)) {
                return accept(item, current.version());
            }
            validate(user, entity, id, current.data(), changes);
        }
        Integer version = dao.update(entity, user, id, mutation, current.version(), changes, delete);
        if (version == null) {
            throw ApiError.notFound();
        }
        if (entity == PURCHASE) {
            if (delete) {
                dao.detachOffers(user, id);
            } else if (changes.keySet().stream().anyMatch(field -> field.name().equals("trackingCode"))
                    && !Objects.equals(current.data().get("trackingCode"), read(changes, "trackingCode"))) {
                dao.clearTracking(id);
            }
        }
        return accept(item, version);
    }

    private void validate(long user, SyncEntity entity, UUID id, Map<String, Object> current, Map<Field, Object> changes) {
        Map<String, Object> effective = new LinkedHashMap<>(current);
        changes.forEach((field, value) -> effective.put(field.name(), value));
        if (entity == PURCHASE || entity == OFFER) {
            requireParent(STORE, user, effective, "storeId");
            if (!reference.currencyExists((String) effective.get("currency"))) {
                throw ApiError.invalid("currency", "Escolha uma moeda ativa.");
            }
        }
        if (entity == OFFER) {
            requireParent(GROUP, user, effective, "productGroupId");
            Object purchase = effective.get("purchaseId");
            if (purchase != null && !Objects.equals(Objects.toString(purchase), Objects.toString(current.get("purchaseId"), null))) {
                requireParent(PURCHASE, user, effective, "purchaseId");
            }
        }
        if (entity == PURCHASE) {
            validatePurchase(id, current, changes, effective);
        }
    }

    private void validatePurchase(UUID id, Map<String, Object> current, Map<Field, Object> changes, Map<String, Object> values) {
        if (!current.isEmpty() && changes.entrySet().stream().anyMatch(entry ->
                CONCLUDED_FIELDS.contains(entry.getKey().name()) && !Objects.equals(
                        Objects.toString(entry.getValue(), null), current.get(entry.getKey().name())))
                && dao.purchaseConcluded(id)) {
            throw new ApiError(422, "PURCHASE_CONCLUDED", "Os dados desta compra concluída estão protegidos.");
        }
        LocalDate purchased = LocalDate.parse(values.get("purchaseDate").toString());
        LocalDate today = LocalDate.now(BUSINESS_ZONE);
        if (purchased.isAfter(today)) {
            throw ApiError.invalid("purchaseDate", "A compra não pode ser no futuro.");
        }
        if (LocalDate.parse(values.get("promisedDate").toString()).isBefore(purchased)) {
            throw ApiError.invalid("promisedDate", "O prazo não pode ser anterior à compra.");
        }
        if (values.get("receivedAt") != null) {
            LocalDate received = LocalDate.parse(values.get("receivedAt").toString());
            if (received.isBefore(purchased) || received.isAfter(today)) {
                throw ApiError.invalid("receivedAt", "Confira a data de recebimento.");
            }
        }
        if (current.get("taxPaidAt") != null && values.get("taxPaidAt") == null) {
            throw ApiError.invalid("taxPaidAt", "O pagamento registrado deve ser preservado.");
        }
        if (values.get("taxAmount") == null && (values.get("taxDueDate") != null || values.get("taxPaidAt") != null)) {
            throw ApiError.invalid("taxAmount", "Informe o valor da taxa.");
        }
    }

    private void requireParent(SyncEntity parent, long user, Map<String, Object> values, String field) {
        if (!dao.active(parent, user, uuid(Objects.toString(values.get(field), null), field))) {
            throw new ApiError(422, "DEPENDENCY_REJECTED", "O registro associado está indisponível.", field);
        }
    }

    private void validateDelete(long user, SyncEntity entity, UUID id) {
        if (entity == STORE) {
            int purchases = dao.countReferences(PURCHASE, "store_id", user, id);
            int offers = dao.countReferences(OFFER, "store_id", user, id);
            if (purchases + offers > 0) {
                throw new ApiError(422, "STORE_IN_USE", "Esta loja ainda está em uso.", null,
                        Map.of("purchases", purchases, "offers", offers));
            }
        }
        if (entity == GROUP && dao.countReferences(OFFER, "product_group_id", user, id) > 0) {
            throw new ApiError(422, "GROUP_IN_USE", "Este grupo ainda tem ofertas.");
        }
    }

    private static Map<Field, Object> fields(SyncEntity entity, Map<String, Object> data, boolean create) {
        if (data == null || data.isEmpty()) {
            throw ApiError.invalid("data", "Informe os dados da alteração.");
        }
        Map<Field, Object> fields = new LinkedHashMap<>();
        for (Field field : entity.fields) {
            if (data.containsKey(field.name()) || create && field.required()) {
                fields.put(field, field.parse(data.get(field.name())));
            }
        }
        if (fields.isEmpty() || fields.keySet().stream().filter(field -> data.containsKey(field.name())).count() != data.size()) {
            throw ApiError.invalid("data", "A alteração contém campos inválidos.");
        }
        return fields;
    }

    private static Object read(Map<Field, Object> changes, String name) {
        return changes.entrySet().stream().filter(entry -> entry.getKey().name().equals(name)).findFirst()
                .map(Map.Entry::getValue).orElse(null);
    }

    @Transactional
    @Scheduled(cron = "0 5 3 * * *", zone = "America/Sao_Paulo")
    public void pruneHistory() {
        dao.pruneHistory();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> pull(long user, String cursor) {
        if (!dao.ownerExists(user)) {
            throw ApiError.notFound();
        }
        String since = decodeCursor(cursor);
        String snapshot = dao.snapshotCursor();
        boolean reset = since == null || Long.compareUnsigned(Long.parseUnsignedLong(since), Long.parseUnsignedLong(snapshot)) > 0;
        if (reset) {
            since = null;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("cursor", encodeCursor(snapshot));
        result.put("reset", reset);
        result.put("stores", dao.changes(STORE, user, since));
        result.put("productGroups", dao.changes(GROUP, user, since));
        result.put("purchases", dao.changes(PURCHASE, user, since));
        result.put("offers", dao.changes(OFFER, user, since));
        result.put("timelines", dao.timelines(user, since));
        result.put("purchaseStates", purchaseStates.snapshots(user));
        result.put("notifications", dao.notifications(user));
        result.put("exchangeRates", reference.rates(since));
        result.put("taxParameters", reference.taxParameters(since));
        result.put("currencies", reference.currencies());
        return result;
    }

    private static int priority(Item item) {
        int order = switch (Objects.toString(item.entity(), "")) {
            case "store" -> 0;
            case "productGroup" -> 1;
            case "purchase" -> 2;
            case "offer" -> 3;
            default -> 8;
        };
        return "delete".equals(item.op()) ? 3 - Math.min(3, order) : 4 + order;
    }

    private static String encodeCursor(String xid) {
        String plain = xid + "." + Instant.now().getEpochSecond();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(plain.getBytes(StandardCharsets.US_ASCII));
    }

    private static String decodeCursor(String cursor) {
        if (cursor == null || cursor.length() > 128) {
            return null;
        }
        try {
            String[] parts = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII).split("\\.", -1);
            if (parts.length == 2) {
                long now = Instant.now().getEpochSecond();
                long date = Long.parseLong(parts[1]);
                if (date <= now && date >= now - Duration.ofDays(30).toSeconds()) {
                    return Long.toUnsignedString(Long.parseUnsignedLong(parts[0]));
                }
            }
        } catch (IllegalArgumentException error) {
            return null;
        }
        return null;
    }

    private static Result accept(Item item, int version) {
        return new Result(item.id(), item.entity(), item.mutationId(), "accepted", version, null, null);
    }

    private static Result reject(Item item, ApiError error, Map<String, Object> current) {
        return new Result(item.id(), item.entity(), item.mutationId(), "rejected", null, error.body(), current);
    }

    private static ApiError constraintError(DataIntegrityViolationException error) {
        String cause = Objects.toString(NestedExceptionUtils.getMostSpecificCause(error).getMessage(), "");
        if (cause.contains("ux_stores_user_name")) {
            return new ApiError(409, "STORE_NAME_TAKEN", "Você já cadastrou esta loja.", "name");
        }
        if (cause.contains("ux_purchases_user_tracking")) {
            return new ApiError(409, "TRACKING_CODE_DUPLICATED", "Você já cadastrou este código.", "trackingCode");
        }
        if (cause.contains("ux_offers_purchase")) {
            return new ApiError(409, "PURCHASE_ALREADY_LINKED", "Esta compra já está ligada a uma oferta.", "purchaseId");
        }
        return ApiError.invalid("data", "O banco recusou os dados da alteração.");
    }
}
