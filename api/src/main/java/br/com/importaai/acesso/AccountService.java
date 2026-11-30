package br.com.importaai.acesso;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import br.com.importaai.acesso.AccountDao.Account;
import br.com.importaai.acesso.AccountDao.RefreshToken;
import br.com.importaai.compartilhado.ApiError;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AccountService {
    record Profile(long id, String name, String email, String role) {
        static Profile from(Account account) {
            return new Profile(account.id(), account.name(), account.email(), account.role());
        }
    }

    record Session(Profile user, String accessToken, String refreshToken, long expiresIn) {}

    private static final Duration ACCESS_DURATION = Duration.ofMinutes(15);
    private static final SecureRandom RANDOM = new SecureRandom();
    private final AccountDao dao;
    private final PasswordEncoder passwords;
    private final JwtEncoder jwt;
    private final String dummyHash;

    AccountService(AccountDao dao, PasswordEncoder passwords, JwtEncoder jwt) {
        this.dao = dao;
        this.passwords = passwords;
        this.jwt = jwt;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public Session register(String name, String email, String password) {
        validateNewPassword(password);
        Account account = dao.create(name.strip(), normalizeEmail(email), passwords.encode(password), "BUYER");
        if (account == null) {
            throw emailTaken();
        }
        return issue(account, UUID.randomUUID(), null);
    }

    @Transactional(noRollbackFor = ApiError.class)
    public Session login(String email, String password) {
        Account account = dao.findByEmailForUpdate(normalizeEmail(email));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (account == null) {
            matches(password, dummyHash);
            throw invalidCredentials();
        }
        if (account.blocked()) {
            if (!matches(password, account.passwordHash())) {
                throw invalidCredentials();
            }
            throw new ApiError(423, "ACCOUNT_BLOCKED", "Esta conta foi bloqueada.");
        }
        if (account.lockedUntil() != null && account.lockedUntil().isAfter(now)) {
            throw locked(Math.max(1, Duration.between(now, account.lockedUntil()).toSeconds()));
        }
        if (!matches(password, account.passwordHash())) {
            int attempts = account.lockedUntil() == null ? account.failedAttempts() + 1 : 1;
            dao.recordFailure(account.id(), attempts, attempts >= 5 ? now.plusMinutes(15) : null);
            if (attempts >= 5) {
                throw locked(900);
            }
            throw invalidCredentials();
        }
        dao.recordLogin(account.id());
        return issue(account, UUID.randomUUID(), null);
    }

    @Transactional(noRollbackFor = ApiError.class)
    public Session refresh(String value) {
        String tokenHash = hash(value);
        RefreshToken token = dao.findToken(tokenHash);
        if (token == null) {
            throw expired();
        }
        Account account = dao.lock(token.userId());
        token = dao.findToken(tokenHash);
        if (account == null || token == null || account.blocked()) {
            throw expired();
        }
        if (token.replacedBy() != null) {
            dao.revokeFamily(account.id(), token.familyId());
            throw expired();
        }
        if (token.revokedAt() != null || !token.expiresAt().isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            throw expired();
        }
        return issue(account, token.familyId(), token.id());
    }

    @Transactional
    public void logout(String value, String pushToken) {
        RefreshToken token = dao.findToken(hash(value));
        if (token == null || dao.lock(token.userId()) == null) {
            return;
        }
        dao.revokeFamily(token.userId(), token.familyId());
        if (pushToken != null) {
            dao.removeDevice(token.userId(), pushToken);
        }
    }

    public Profile profile(long id) {
        Account account = dao.find(id);
        if (account == null) {
            throw ApiError.notFound();
        }
        return Profile.from(account);
    }

    @Transactional
    public Profile update(long id, String name, String email) {
        Account account = dao.lock(id);
        if (account == null) {
            throw ApiError.notFound();
        }
        try {
            return Profile.from(dao.update(id, name == null ? account.name() : name.strip(),
                    email == null ? account.email() : normalizeEmail(email)));
        } catch (DuplicateKeyException error) {
            throw emailTaken();
        }
    }

    @Transactional
    public void delete(long id) {
        Account account = dao.lock(id);
        if (account != null && !account.role().equals("BUYER")) {
            throw new ApiError(403, "FORBIDDEN", "A conta administrativa deve ser gerenciada pelo operador.");
        }
        dao.delete(id);
    }

    @Transactional
    public void registerDevice(long id, String token) {
        Account account = dao.lock(id);
        if (account == null) {
            throw ApiError.notFound();
        }
        if (account.blocked()) {
            throw new ApiError(423, "ACCOUNT_BLOCKED", "Esta conta foi bloqueada.");
        }
        dao.registerDevice(id, token);
    }

    void createAdmin(String email, String password) {
        validateNewPassword(password);
        dao.create("Administração", normalizeEmail(email), passwords.encode(password), "ADMIN");
    }

    private Session issue(Account account, UUID family, Long replace) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        long tokenId = dao.addToken(account.id(), family, hash(refreshToken), now.plusDays(7));
        if (replace != null) {
            dao.replaceToken(replace, tokenId);
        }
        var claims = JwtClaimsSet.builder().issuer(SecurityConfig.ISSUER)
                .subject(Long.toString(account.id())).claim("role", account.role()).claim("roles", List.of(account.role()))
                .issuedAt(now.toInstant()).expiresAt(now.toInstant().plus(ACCESS_DURATION)).build();
        String accessToken = jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new Session(Profile.from(account), accessToken, refreshToken, ACCESS_DURATION.toSeconds());
    }

    private boolean matches(String password, String encoded) {
        return password.getBytes(StandardCharsets.UTF_8).length <= 72 && passwords.matches(password, encoded);
    }

    private static void validateNewPassword(String password) {
        if (password.length() < 8 || password.getBytes(StandardCharsets.UTF_8).length > 72
                || password.codePoints().noneMatch(Character::isLetter) || !password.matches("(?s).*\\d.*")) {
            throw ApiError.invalid("password", "Use ao menos 8 caracteres com letras e números, até 72 bytes.");
        }
    }

    private static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static ApiError invalidCredentials() {
        return new ApiError(401, "INVALID_CREDENTIALS", "E-mail ou senha incorretos.");
    }

    private static ApiError locked(long retryAfterSeconds) {
        return new ApiError(423, "ACCOUNT_LOCKED", "Tente novamente após o bloqueio.", null,
                Map.of("retryAfterSeconds", retryAfterSeconds));
    }

    private static ApiError expired() {
        return new ApiError(410, "SESSION_EXPIRED", "Sua sessão expirou. Entre novamente.");
    }

    private static ApiError emailTaken() {
        return new ApiError(409, "EMAIL_TAKEN", "Este e-mail já tem conta.", "email");
    }
}
