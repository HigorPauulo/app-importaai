package br.com.importaai.admin;

import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class AdminDao {
    private final JdbcTemplate jdbc;

    AdminDao(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    List<Map<String, Object>> users(String query, String status) {
        return jdbc.queryForList("""
                select u.id, u.name, u.email, u.role, u.is_blocked as blocked, u.blocked_at as "blockedAt", a.name as "blockedBy"
                from users u left join users a on u.blocked_by = a.id
                where (strpos(lower(u.name), lower(?)) > 0 or strpos(lower(u.email), lower(?)) > 0 or ? = '')
                and (? = '' or u.is_blocked = (? = 'BLOCKED')) order by u.name, u.id limit 200
                """, query, query, query, status, status);
    }

    boolean block(long id, long actor) {
        return jdbc.update("""
                update users set is_blocked = true, blocked_by = ?, blocked_at = coalesce(blocked_at, now())
                where id = ? and role = 'BUYER'
                """, actor, id) > 0;
    }

    boolean unblock(long id) {
        return jdbc.update("""
                update users set is_blocked = false, blocked_by = null, blocked_at = null, failed_login_attempts = 0, locked_until = null
                where id = ? and role = 'BUYER'
                """, id) > 0;
    }

    void revokeSessionsAndDevices(long id) {
        jdbc.update("update refresh_tokens set revoked_at = now() where user_id = ? and revoked_at is null", id);
        jdbc.update("delete from devices where user_id = ?", id);
    }

    int staleTracking() {
        return jdbc.queryForObject("""
                select count(*) from purchases where deleted_at is null and archived_at is null and received_at is null
                and (tracking_checked_at is null or tracking_checked_at < now() - interval '1 day')
                and coalesce((select stage from tracking_events where purchase_id = purchases.id and stage <> 'OTHER'
                    order by occurred_at desc, id desc limit 1), '') not in ('DELIVERED', 'RETURNED')
                """, Integer.class);
    }
}
