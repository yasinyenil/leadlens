package dev.leadlens.extraction.internal.llm;

import dev.leadlens.shared.retention.RetentionProperties;
import dev.leadlens.shared.retention.RetentionTask;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** docs/07: the {@code llm_call} log is kept for 180 days. */
@Service
@Transactional
class LlmCallRetention implements RetentionTask {

    private final JdbcClient jdbc;
    private final RetentionProperties properties;

    LlmCallRetention(JdbcClient jdbc, RetentionProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Override
    public String name() {
        return "llm_call";
    }

    @Override
    public int apply(Instant now) {
        return jdbc.sql("delete from llm_call where created_at < :cutoff")
                .param("cutoff", Timestamp.from(now.minus(properties.llmCalls())))
                .update();
    }
}
