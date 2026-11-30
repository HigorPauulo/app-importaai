package br.com.importaai.compartilhado;

import java.util.LinkedHashMap;
import java.util.Map;

public class ApiError extends RuntimeException {
    private final int status;
    private final String code;
    private final String field;
    private final Map<String, Object> details;

    public ApiError(int status, String code, String message) {
        this(status, code, message, null, Map.of());
    }

    public ApiError(int status, String code, String message, String field) {
        this(status, code, message, field, Map.of());
    }

    public ApiError(int status, String code, String message, String field, Map<String, Object> details) {
        super(message);
        this.status = status;
        this.code = code;
        this.field = field;
        this.details = details;
    }

    public int status() {
        return status;
    }

    public Map<String, Object> body() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("message", getMessage());
        if (field != null) {
            body.put("field", field);
        }
        body.putAll(details);
        return body;
    }

    public static ApiError invalid(String field, String message) {
        return new ApiError(400, "VALIDATION_ERROR", message, field);
    }

    public static ApiError notFound() {
        return new ApiError(404, "NOT_FOUND", "Registro não encontrado.");
    }
}
