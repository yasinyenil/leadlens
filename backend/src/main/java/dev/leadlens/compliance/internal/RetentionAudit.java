package dev.leadlens.compliance.internal;

import dev.leadlens.shared.Uuids;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Writes the {@code RETENTION_RUN} audit event: counts only, never the rows themselves. */
@Repository
class RetentionAudit {

    private final JdbcClient jdbc;

    RetentionAudit(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void record(RetentionService.Result result) {
        // the names are fixed identifiers of the tasks (no quotes), so building the JSON by hand is safe
        String removed = result.removed().entrySet().stream()
                .map(e -> "\"" + e.getKey() + "\": " + e.getValue())
                .collect(Collectors.joining(", ", "{", "}"));
        String failed =
                result.failed().stream().map(name -> "\"" + name + "\"").collect(Collectors.joining(", ", "[", "]"));
        jdbc.sql("""
                        insert into audit_event (id, actor, action, target, details)
                        values (:id, 'system', 'RETENTION_RUN', null, cast(:details as jsonb))
                        """)
                .param("id", Uuids.v7())
                .param("details", "{\"removed\": " + removed + ", \"failed\": " + failed + "}")
                .update();
    }
}
