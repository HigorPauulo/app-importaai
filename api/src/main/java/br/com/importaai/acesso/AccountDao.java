package br.com.importaai.acesso;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
class AccountDao {
    record Account(long id, String name, String email, String role, String passwordHash,
                   boolean blocked, int failedAttempts, OffsetDateTime lockedUntil) {}

    record RefreshToken(long id, long userId, UUID familyId, OffsetDateTime expiresAt,
                        OffsetDateTime revokedAt, Long replacedBy) {}

    private static final RowMapper<Account> ACCOUNT = (rs, row) -> new Account(
            rs.getLong("id"), rs.getString("name"), rs.getString("email"), rs.getString("role"),
            rs.getString("password_hash"), rs.getBoolean("is_blocked"), rs.getInt("failed_login_attempts"),
            rs.getObject("locked_until", OffsetDateTime.class));

    private final JdbcTemplate jdbc;

    AccountDao(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Account create(String name, String email, String hash, String role) {
        return first(jdbc.query("""
                insert into users (name, email, password_hash, role)
                values (?, ?, ?, ?) on conflict (email) do nothing returning *
                """, ACCOUNT, name, email, hash, role));
    }

    Account findByEmailForUpdate(String email) {
        return first(jdbc.query("select * from users where email = ? for update", ACCOUNT, email));
    }

    Account find(long id) {
        return first(jdbc.query("select * from users where id = ?", ACCOUNT, id));
    }

    Account lock(long id) {
        return first(jdbc.query("select * from users where id = ? for update", ACCOUNT, id));
    }

    void recordFailure(long id, int attempts, OffsetDateTime lockedUntil) {
        jdbc.update("update users set failed_login_attempts = ?, locked_until = ? where id = ?", attempts, lockedUntil, id);
    }

    void recordLogin(long id) {
        jdbc.update("update users set failed_login_attempts = 0, locked_until = null, last_login_at = now() where id = ?", id);
    }

    Account update(long id, String name, String email) {
        return jdbc.queryForObject("update users set name = ?, email = ? where id = ? returning *", ACCOUNT, name, email, id);
    }

    void delete(long id) {
        jdbc.update("delete from users where id = ?", id);
    }

    RefreshToken findToken(String hash) {
        return first(jdbc.query("select * from refresh_tokens where token_hash = ?", (rs, row) -> new RefreshToken(
                rs.getLong("id"), rs.getLong("user_id"), rs.getObject("family_id", UUID.class),
                rs.getObject("expires_at", OffsetDateTime.class), rs.getObject("revoked_at", OffsetDateTime.class),
                rs.getObject("replaced_by", Long.class)), hash));
    }

    long addToken(long userId, UUID familyId, String hash, OffsetDateTime expiresAt) {
        return jdbc.queryForObject("""
                insert into refresh_tokens (user_id, family_id, token_hash, expires_at)
                values (?, ?, ?, ?) returning id
                """, Long.class, userId, familyId, hash, expiresAt);
    }

    void replaceToken(long id, long replacement) {
        jdbc.update("update refresh_tokens set revoked_at = now(), replaced_by = ? where id = ?", replacement, id);
    }

    void revokeFamily(long userId, UUID family) {
        jdbc.update("update refresh_tokens set revoked_at = now() where user_id = ? and family_id = ? and revoked_at is null",
                userId, family);
    }

    void removeDevice(long userId, String token) {
        jdbc.update("delete from devices where user_id = ? and push_token = ?", userId, token);
    }

    void registerDevice(long userId, String token) {
        jdbc.update("""
                insert into devices (user_id, push_token) values (?, ?)
                on conflict (push_token) do update set user_id = excluded.user_id, last_seen_at = now()
                """, userId, token);
    }

    private static <T> T first(List<T> rows) {
        return rows.isEmpty() ? null : rows.getFirst();
    }
}
