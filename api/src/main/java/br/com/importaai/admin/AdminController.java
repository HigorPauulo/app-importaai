package br.com.importaai.admin;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import br.com.importaai.referencia.ReferenceDao;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
class AdminController {
    record Rate(@NotBlank String currency, @NotNull LocalDate rateDate,
                @NotNull @Positive @Digits(integer = 12, fraction = 6) BigDecimal rate) {}
    record Tax(@NotNull LocalDate validFrom, @NotNull @Positive @Digits(integer = 10, fraction = 2) BigDecimal thresholdUsd,
               @NotNull @DecimalMin("0") @DecimalMax("1") @Digits(integer = 1, fraction = 4) BigDecimal rateUpToThreshold,
               @NotNull @DecimalMin("0") @DecimalMax("1") @Digits(integer = 1, fraction = 4) BigDecimal rateAboveThreshold,
               @NotNull @PositiveOrZero @Digits(integer = 10, fraction = 2) BigDecimal deductionUsd,
               @NotNull @DecimalMin("0") @DecimalMax(value = "1", inclusive = false) @Digits(integer = 1, fraction = 4) BigDecimal icmsRate) {}

    private final AdminService service;

    AdminController(AdminService service) {
        this.service = service;
    }

    @GetMapping("/users")
    List<Map<String, Object>> users(@RequestParam(defaultValue = "") String query,
                                   @RequestParam(defaultValue = "") String status) {
        return service.users(query, status);
    }

    @PostMapping("/users/{id}/block")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void block(@PathVariable long id, @AuthenticationPrincipal Jwt token) {
        service.block(id, Long.parseLong(token.getSubject()));
    }

    @PostMapping("/users/{id}/unblock")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unblock(@PathVariable long id) {
        service.unblock(id);
    }

    @GetMapping("/exchange-rates")
    List<ReferenceDao.Rate> rates() {
        return service.rates();
    }

    @PostMapping("/exchange-rates")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveRate(@Valid @RequestBody Rate body, @AuthenticationPrincipal Jwt token) {
        service.saveRate(Long.parseLong(token.getSubject()), body);
    }

    @GetMapping("/tax-parameters")
    List<ReferenceDao.Tax> taxes() {
        return service.taxes();
    }

    @PostMapping("/tax-parameters")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveTax(@Valid @RequestBody Tax body, @AuthenticationPrincipal Jwt token) {
        service.saveTax(Long.parseLong(token.getSubject()), body);
    }

    @GetMapping("/integration-health")
    Map<String, Object> health() {
        return service.health();
    }
}
