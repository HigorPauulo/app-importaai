package br.com.importaai.compartilhado;

import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class IntegrationRuns {
    private final JdbcTemplate jdbc;

    IntegrationRuns(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Long start(String integration, String source, int maxMinutes) {
        jdbc.update("""
                update integration_runs set status = 'FAILED', finished_at = now(), error_summary = 'Execução interrompida'
                where integration = ? and status = 'RUNNING' and started_at < now() - make_interval(mins => ?)
                """, integration, maxMinutes);
        List<Long> ids = jdbc.query("""
                insert into integration_runs (integration, source) values (?, ?)
                on conflict (integration) where status = 'RUNNING' do nothing returning id
                """, (rs, row) -> rs.getLong(1), integration, source);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    public void finish(long id, int checked, int imported, int failures, String summary) {
        String status = failures == 0 ? "SUCCESS" : failures >= checked ? "FAILED" : "PARTIAL";
        jdbc.update("""
                update integration_runs set status = ?, finished_at = now(), items_checked = ?, items_imported = ?,
                  failures = ?, error_summary = ? where id = ? and status = 'RUNNING'
                """, status, checked, imported, failures, summary, id);
    }

    public List<Map<String, Object>> recent() {
        return jdbc.queryForList("""
                select integration, source, status, started_at as "startedAt", finished_at as "finishedAt",
                  items_checked as "itemsChecked", items_imported as "itemsImported", failures, error_summary as "errorSummary"
                from integration_runs order by started_at desc limit 20
                """);
    }
}
