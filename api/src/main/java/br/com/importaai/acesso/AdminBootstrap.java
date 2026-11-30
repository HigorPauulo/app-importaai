package br.com.importaai.acesso;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class AdminBootstrap {
    @Bean
    ApplicationRunner createAdmin(AccountService service,
                                  @Value("${IMPORTAAI_ADMIN_EMAIL:}") String email,
                                  @Value("${IMPORTAAI_ADMIN_PASSWORD:}") String password) {
        return args -> {
            if (email.isBlank() && password.isBlank()) {
                return;
            }
            if (email.isBlank() || password.isBlank()) {
                throw new IllegalStateException("Defina e-mail e senha para provisionar a conta administrativa.");
            }
            service.createAdmin(email, password);
        };
    }
}
