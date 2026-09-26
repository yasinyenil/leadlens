package dev.leadlens.support;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/**
 * Gives every integration test an empty database (applied to all {@code @Tag("integration")} tests through JUnit's
 * extension autodetection, see {@code junit-platform.properties}).
 *
 * <p>The ITs share one Spring context, and with it one database, as long as their configuration is the same. The
 * pipeline runs in asynchronous listeners, so a test's cleanup could run while the previous test's events were still
 * being handled, and a late listener then wrote rows into the next test. This waits for the event publication
 * registry to drain first, then truncates every application table. ≈ Respawn's {@code ResetAsync} in an xUnit
 * fixture.
 */
public class CleanDatabaseExtension implements BeforeEachCallback {

    /** A listener that failed leaves its publication open for good; after this the test goes ahead anyway. */
    private static final Duration DRAIN_TIMEOUT = Duration.ofSeconds(5);

    @Override
    public void beforeEach(ExtensionContext context) throws InterruptedException {
        if (!context.getTags().contains("integration")) {
            return;
        }
        JdbcTemplate jdbc = SpringExtension.getApplicationContext(context).getBean(JdbcTemplate.class);
        awaitEventsHandled(jdbc);
        List<String> tables = jdbc.queryForList("""
                select quote_ident(table_name) from information_schema.tables
                 where table_schema = current_schema() and table_type = 'BASE TABLE'
                   and table_name <> 'flyway_schema_history' and table_name not like 'jobrunr%'
                """, String.class);
        if (!tables.isEmpty()) {
            jdbc.execute("truncate table " + String.join(", ", tables) + " cascade");
        }
    }

    private static void awaitEventsHandled(JdbcTemplate jdbc) throws InterruptedException {
        Instant deadline = Instant.now().plus(DRAIN_TIMEOUT);
        while (Instant.now().isBefore(deadline)) {
            Integer open = jdbc.queryForObject(
                    "select count(*) from event_publication where completion_date is null", Integer.class);
            if (open == null || open == 0) {
                return;
            }
            Thread.sleep(50);
        }
    }
}
