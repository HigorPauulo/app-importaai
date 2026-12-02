package br.com.importaai.sincronizacao;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class SyncDao {
    record Stored(UUID mutation, int version, Map<String, Object> data) {}

    private final JdbcTemplate jdbc;

    SyncDao(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    boolean lockOwner(long userId) {
        return !jdbc.queryForList("select id from users where id = ? for update", Long.class, userId).isEmpty();
    }

    boolean ownerExists(long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from users where id = ?)", Boolean.class, userId));
    }

    Stored find(SyncEntity entity, long userId, UUID id) {
        return jdbc.query("select * from " + entity.table + " where user_id = ? and id = ? for update",
                (rs, row) -> new Stored(rs.getObject("last_mutation_id", UUID.class), rs.getInt("row_version"),
                        serialize(rs, entity)), userId, id).stream().findFirst().orElse(null);
    }

    boolean active(SyncEntity entity, long userId, UUID id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from " + entity.table
                + " where user_id = ? and id = ? and deleted_at is null)", Boolean.class, userId, id));
    }

    boolean matches(SyncEntity entity, long userId, UUID id, Map<SyncEntity.Field, Object> fields) {
        // Compara nos tipos do PostgreSQL para respeitar decimais, fusos e valores nulos no reenvio.
        String predicates = fields.keySet().stream()
                .map(field -> field.column() + " is not distinct from ?").collect(Collectors.joining(" and "));
        List<Object> args = new ArrayList<>(List.of(userId, id));
        args.addAll(fields.values());
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from " + entity.table
                + " where user_id = ? and id = ? and " + predicates + ")", Boolean.class, args.toArray()));
    }

    Integer insert(SyncEntity entity, long userId, UUID id, UUID mutation, Map<SyncEntity.Field, Object> fields) {
        String columns = fields.keySet().stream().map(SyncEntity.Field::column).collect(Collectors.joining(", "));
        String parameters = String.join(", ", Collections.nCopies(fields.size(), "?"));
        List<Object> args = new ArrayList<>(List.of(id, userId, mutation));
        args.addAll(fields.values());
        return jdbc.query("insert into " + entity.table + " (id, user_id, last_mutation_id, " + columns
                        + ") values (?, ?, ?, " + parameters + ") on conflict (id) do nothing returning row_version",
                (rs, row) -> rs.getInt(1), args.toArray()).stream().findFirst().orElse(null);
    }

    Integer update(SyncEntity entity, long userId, UUID id, UUID mutation, int version,
                   Map<SyncEntity.Field, Object> fields, boolean delete) {
        String assignments = delete ? "deleted_at = now()" : fields.keySet().stream()
                .map(field -> field.column() + " = ?").collect(Collectors.joining(", "));
        List<Object> args = new ArrayList<>();
        if (!delete) {
            args.addAll(fields.values());
        }
        args.addAll(List.of(mutation, userId, id, version));
        return jdbc.query("update " + entity.table + " set " + assignments + ", last_mutation_id = ?"
                        + " where user_id = ? and id = ? and row_version = ? and deleted_at is null returning row_version",
                (rs, row) -> rs.getInt(1), args.toArray()).stream().findFirst().orElse(null);
    }

    int countReferences(SyncEntity entity, String column, long userId, UUID id) {
        // Os nomes vêm das relações fixas do serviço, e os valores sempre são parâmetros.
        return jdbc.queryForObject("select count(*) from " + entity.table + " where " + column
                + " = ? and user_id = ? and deleted_at is null", Integer.class, id, userId);
    }

    void detachOffers(long userId, UUID purchaseId) {
        jdbc.update("update offers set purchase_id = null where user_id = ? and purchase_id = ? and deleted_at is null",
                userId, purchaseId);
    }

    void clearTracking(UUID purchaseId) {
        jdbc.update("delete from tracking_events where purchase_id = ?", purchaseId);
        jdbc.update("update purchases set tracking_checked_at = null where id = ?", purchaseId);
    }

    boolean purchaseConcluded(UUID purchaseId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select received_at is not null or coalesce(
                    (select stage in ('DELIVERED', 'RETURNED') from tracking_events
                      where purchase_id = p.id and stage <> 'OTHER' order by occurred_at desc, id desc limit 1), false)
                from purchases p where id = ?
                """, Boolean.class, purchaseId));
    }

    void markRead(long userId, List<Long> ids) {
        jdbc.batchUpdate("update notifications set read_at = now() where user_id = ? and id = ? and read_at is null",
                ids, 200, (statement, id) -> {
                    statement.setLong(1, userId);
                    statement.setLong(2, id);
                });
    }

    String snapshotCursor() {
        return jdbc.queryForObject("select pg_snapshot_xmin(pg_current_snapshot())::text", String.class);
    }

    List<Map<String, Object>> changes(SyncEntity entity, long userId, String cursor) {
        String where = cursor == null ? "deleted_at is null" : "change_xid >= cast(? as xid8)";
        Object[] args = cursor == null ? new Object[]{userId} : new Object[]{userId, cursor};
        return jdbc.query("select * from " + entity.table + " where user_id = ? and " + where + " order by id",
                (rs, row) -> serialize(rs, entity), args);
    }

    Set<UUID> changedTimelines(long userId, String cursor) {
        if (cursor == null) {
            return Set.copyOf(jdbc.query("select id from purchases where user_id = ? and deleted_at is null",
                    (rs, row) -> rs.getObject(1, UUID.class), userId));
        }
        return Set.copyOf(jdbc.query("""
                select p.id from purchases p where p.user_id = ? and p.deleted_at is null
                and (p.change_xid >= cast(? as xid8)
                     or exists (select 1 from tracking_events e where e.purchase_id = p.id and e.change_xid >= cast(? as xid8)))
                """, (rs, row) -> rs.getObject(1, UUID.class), userId, cursor, cursor));
    }

    List<Map<String, Object>> timelines(long userId, String cursor) {
        Map<UUID, List<Map<String, Object>>> timelines = new LinkedHashMap<>();
        changedTimelines(userId, cursor).forEach(id -> timelines.put(id, new ArrayList<>()));
        if (timelines.isEmpty()) {
            return List.of();
        }
        jdbc.query("""
                select e.* from tracking_events e join purchases p on p.id = e.purchase_id
                where p.user_id = ? and p.deleted_at is null and p.id = any(?) order by e.occurred_at, e.id
                """, rs -> {
            var events = timelines.get(rs.getObject("purchase_id", UUID.class));
            if (events != null) {
                Map<String, Object> event = new LinkedHashMap<>();
                event.put("id", rs.getLong("id"));
                event.put("occurredAt", value(rs.getObject("occurred_at", OffsetDateTime.class)));
                event.put("description", rs.getString("description"));
                event.put("location", rs.getString("location"));
                event.put("stage", rs.getString("stage"));
                events.add(event);
            }
        }, userId, timelines.keySet().toArray(UUID[]::new));
        return timelines.entrySet().stream().map(entry -> Map.<String, Object>of(
                "purchaseId", entry.getKey().toString(), "events", entry.getValue())).toList();
    }

    List<Map<String, Object>> notifications(long userId) {
        return jdbc.query("""
                select id, purchase_id, reason, message, created_at, read_at from (
                  select n.*, count(read_at) over (order by created_at desc, id desc) as read_rank
                  from notifications n where user_id = ?
                    and (reason <> 'STALLED' or occurrence_key = (
                      select e.id::text from tracking_events e where e.purchase_id = n.purchase_id
                      order by e.occurred_at desc, e.id desc limit 1
                    ))
                ) retained where read_at is null or read_rank <= 50 order by created_at desc, id desc
                """, (rs, row) -> {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("id", rs.getLong("id"));
            data.put("purchaseId", rs.getString("purchase_id"));
            data.put("reason", rs.getString("reason"));
            data.put("message", rs.getString("message"));
            data.put("createdAt", value(rs.getObject("created_at", OffsetDateTime.class)));
            data.put("readAt", value(rs.getObject("read_at", OffsetDateTime.class)));
            return data;
        }, userId);
    }

    void pruneHistory() {
        jdbc.update("delete from offers where deleted_at < now() - interval '30 days'");
        jdbc.update("delete from purchases where deleted_at < now() - interval '30 days'");
        jdbc.update("""
                delete from product_groups g where g.deleted_at < now() - interval '30 days'
                  and not exists (select 1 from offers where product_group_id = g.id)
                """);
        jdbc.update("""
                delete from stores s where s.deleted_at < now() - interval '30 days'
                  and not exists (select 1 from purchases where store_id = s.id)
                  and not exists (select 1 from offers where store_id = s.id)
                """);
        jdbc.update("delete from refresh_tokens where expires_at < now()");
        jdbc.update("delete from integration_runs where finished_at < now() - interval '90 days'");
    }

    private static Map<String, Object> serialize(ResultSet rs, SyncEntity entity) throws SQLException {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", rs.getString("id"));
        data.put("rowVersion", rs.getInt("row_version"));
        data.put("createdAt", value(rs.getObject("created_at", OffsetDateTime.class)));
        data.put("updatedAt", value(rs.getObject("updated_at", OffsetDateTime.class)));
        data.put("deletedAt", value(rs.getObject("deleted_at", OffsetDateTime.class)));
        for (var field : entity.fields) {
            Object raw = switch (field.kind()) {
                case DATE -> rs.getObject(field.column(), LocalDate.class);
                case PAYMENT_DATE -> {
                    OffsetDateTime date = rs.getObject(field.column(), OffsetDateTime.class);
                    yield date == null ? null : date.atZoneSameInstant(SyncEntity.BUSINESS_ZONE).toLocalDate();
                }
                case INSTANT -> rs.getObject(field.column(), OffsetDateTime.class);
                case MONEY, FREIGHT -> rs.getBigDecimal(field.column());
                default -> rs.getString(field.column());
            };
            data.put(field.name(), value(raw));
        }
        return data;
    }

    private static String value(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal.toPlainString();
        }
        return value == null ? null : value.toString();
    }
}
