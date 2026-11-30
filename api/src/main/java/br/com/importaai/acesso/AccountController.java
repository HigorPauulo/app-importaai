package br.com.importaai.acesso;

import java.util.Map;

import br.com.importaai.acesso.AccountService.Profile;
import br.com.importaai.acesso.AccountService.Session;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
class AccountController {
    record Register(@NotBlank @Size(max = 120) String name,
                    @NotBlank @Email @Size(max = 180) String email,
                    @NotBlank @Size(max = 72) String password) {}

    record Login(@NotBlank @Email @Size(max = 180) String email, @NotBlank @Size(max = 256) String password) {}

    record Refresh(@NotBlank @Size(max = 128) String refreshToken, @Size(max = 255) String pushToken) {}

    record Update(@Size(max = 120) @Pattern(regexp = "(?s).*\\S.*") String name,
                  @Email @Size(max = 180) @Pattern(regexp = ".+@.+") String email) {}

    record Device(@NotBlank @Size(max = 255) String pushToken) {}

    private final AccountService service;

    AccountController(AccountService service) {
        this.service = service;
    }

    @GetMapping("/health")
    Map<String, String> health() {
        return Map.of("status", "UP");
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    Session register(@Valid @RequestBody Register body) {
        return service.register(body.name(), body.email(), body.password());
    }

    @PostMapping("/auth/login")
    Session login(@Valid @RequestBody Login body) {
        return service.login(body.email(), body.password());
    }

    @PostMapping("/auth/refresh")
    Session refresh(@Valid @RequestBody Refresh body) {
        return service.refresh(body.refreshToken());
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@Valid @RequestBody Refresh body) {
        service.logout(body.refreshToken(), body.pushToken());
    }

    @GetMapping("/me")
    Profile profile(@AuthenticationPrincipal Jwt token) {
        return service.profile(Long.parseLong(token.getSubject()));
    }

    @PatchMapping("/me")
    Profile update(@AuthenticationPrincipal Jwt token, @Valid @RequestBody Update body) {
        return service.update(Long.parseLong(token.getSubject()), body.name(), body.email());
    }

    @DeleteMapping("/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt token) {
        service.delete(Long.parseLong(token.getSubject()));
    }

    @PostMapping("/devices")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void registerDevice(@AuthenticationPrincipal Jwt token, @Valid @RequestBody Device body) {
        service.registerDevice(Long.parseLong(token.getSubject()), body.pushToken());
    }
}
