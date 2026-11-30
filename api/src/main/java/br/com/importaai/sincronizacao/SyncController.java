package br.com.importaai.sincronizacao;

import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/sync")
class SyncController {
    private final SyncService service;

    SyncController(SyncService service) {
        this.service = service;
    }

    @PostMapping("/push")
    Map<String, Object> push(@AuthenticationPrincipal Jwt token, @RequestBody SyncService.Push body) {
        return service.push(Long.parseLong(token.getSubject()), body);
    }

    @GetMapping("/pull")
    Map<String, Object> pull(@AuthenticationPrincipal Jwt token, @RequestParam(required = false) String cursor) {
        return service.pull(Long.parseLong(token.getSubject()), cursor);
    }
}
