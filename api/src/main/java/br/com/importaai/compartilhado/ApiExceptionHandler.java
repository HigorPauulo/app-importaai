package br.com.importaai.compartilhado;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(ApiError.class)
    ResponseEntity<Map<String, Object>> handleApiError(ApiError error) {
        return ResponseEntity.status(error.status()).body(error.body());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, Object>> handleInvalidField(MethodArgumentNotValidException error) {
        var field = error.getBindingResult().getFieldError();
        return handleApiError(ApiError.invalid(
                field == null ? null : field.getField(), "Confira os dados informados."));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, Object>> handleInvalidBody() {
        return handleApiError(ApiError.invalid(null, "Corpo da requisição inválido."));
    }
}
