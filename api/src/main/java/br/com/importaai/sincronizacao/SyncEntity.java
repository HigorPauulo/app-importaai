package br.com.importaai.sincronizacao;

import static br.com.importaai.sincronizacao.SyncEntity.Kind.*;

import br.com.importaai.compartilhado.ApiError;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

enum SyncEntity {
    STORE("store", "stores",
            new Field("name", "name", TEXT, true, 120), new Field("countryCode", "country_code", COUNTRY, false, 2),
            new Field("website", "website", URL, false, 255)),
    GROUP("productGroup", "product_groups", new Field("name", "name", TEXT, true, 180)),
    PURCHASE("purchase", "purchases",
            new Field("storeId", "store_id", ID, true, 0),
            new Field("productDescription", "product_description", TEXT, true, 180),
            new Field("trackingCode", "tracking_code", TRACKING, true, 40),
            new Field("purchaseDate", "purchase_date", DATE, true, 0),
            new Field("promisedDate", "promised_date", DATE, true, 0),
            new Field("amount", "amount", MONEY, true, 0),
            new Field("shippingAmount", "shipping_amount", FREIGHT, false, 0),
            new Field("currency", "currency", CURRENCY, true, 3),
            new Field("taxAmount", "tax_amount", MONEY, false, 0),
            new Field("taxDueDate", "tax_due_date", DATE, false, 0),
            new Field("taxPaidAt", "tax_paid_at", PAYMENT_DATE, false, 0),
            new Field("receivedAt", "received_at", DATE, false, 0),
            new Field("notes", "notes", TEXT, false, 2000),
            new Field("archivedAt", "archived_at", INSTANT, false, 0)),
    OFFER("offer", "offers",
            new Field("productGroupId", "product_group_id", ID, true, 0),
            new Field("storeId", "store_id", ID, true, 0),
            new Field("price", "price", MONEY, true, 0),
            new Field("shippingAmount", "shipping_amount", FREIGHT, false, 0),
            new Field("currency", "currency", CURRENCY, true, 3),
            new Field("productUrl", "product_url", URL, false, 500),
            new Field("purchaseId", "purchase_id", ID, false, 0));

    static final ZoneId BUSINESS_ZONE = ZoneId.of("America/Sao_Paulo");
    private static final Pattern DECIMAL = Pattern.compile("\\d{1,10}(\\.\\d{1,2})?");

    enum Kind { TEXT, ID, DATE, INSTANT, PAYMENT_DATE, MONEY, FREIGHT, TRACKING, COUNTRY, CURRENCY, URL }

    record Field(String name, String column, Kind kind, boolean required, int maxLength) {
        Object parse(Object raw) {
            if (raw == null && !required && kind != FREIGHT) {
                return null;
            }
            if (!(raw instanceof String value) || maxLength > 0 && value.length() > maxLength) {
                throw invalid();
            }
            try {
                return switch (kind) {
                    case TEXT -> required && value.isBlank() ? fail() : value.strip();
                    case ID -> uuid(value, name);
                    case DATE -> LocalDate.parse(value);
                    case INSTANT -> OffsetDateTime.parse(value);
                    case PAYMENT_DATE -> value.length() == 10
                            ? LocalDate.parse(value).atStartOfDay(BUSINESS_ZONE).toOffsetDateTime()
                            : OffsetDateTime.parse(value);
                    case MONEY, FREIGHT -> parseMoney(value);
                    case TRACKING -> value.matches("[A-Z0-9]{8,40}") ? value : fail();
                    case COUNTRY -> value.matches("[A-Z]{2}") ? value : fail();
                    case CURRENCY -> value.matches("[A-Z]{3}") ? value : fail();
                    case URL -> value.matches("(?i)^https?://[^\\s]+$") ? value : fail();
                };
            } catch (DateTimeParseException error) {
                throw invalid();
            }
        }

        private BigDecimal parseMoney(String value) {
            if (!DECIMAL.matcher(value).matches()) {
                throw invalid();
            }
            BigDecimal number = new BigDecimal(value).setScale(2);
            if (kind == MONEY && number.signum() == 0) {
                throw invalid();
            }
            return number;
        }

        private String fail() {
            throw invalid();
        }

        private ApiError invalid() {
            return ApiError.invalid(name, "Confira o valor de " + name + ".");
        }
    }

    final String name;
    final String table;
    final List<Field> fields;

    SyncEntity(String name, String table, Field... fields) {
        this.name = name;
        this.table = table;
        this.fields = List.of(fields);
    }

    static SyncEntity parse(String name) {
        return Arrays.stream(values()).filter(entity -> entity.name.equals(name)).findFirst()
                .orElseThrow(() -> ApiError.invalid("entity", "Entidade inválida."));
    }

    static UUID uuid(String value, String field) {
        try {
            UUID id = UUID.fromString(value);
            if (id.version() == 7 && id.variant() == 2 && id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException | NullPointerException error) {
            throw ApiError.invalid(field, "Identificador inválido.");
        }
        throw ApiError.invalid(field, "Identificador UUID v7 obrigatório.");
    }
}
