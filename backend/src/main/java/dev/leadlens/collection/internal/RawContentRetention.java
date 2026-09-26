package dev.leadlens.collection.internal;

import dev.leadlens.shared.retention.RetentionProperties;
import dev.leadlens.shared.retention.RetentionTask;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * docs/07: the payload of a raw document is emptied after 90 days. The hash stays, so an unchanged page is still
 * recognised, and so do URL and fetch time, which the provenance of every field points to. A document still waiting
 * for extraction keeps its content.
 */
@Service
@Transactional
class RawContentRetention implements RetentionTask {

    private final JdbcClient jdbc;
    private final RetentionProperties properties;

    RawContentRetention(JdbcClient jdbc, RetentionProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Override
    public String name() {
        return "raw_document.content";
    }

    @Override
    public int apply(Instant now) {
        return jdbc.sql("""
                        update raw_document set content = '', clean_text = null
                         where fetched_at < :cutoff and processing_status <> 'PENDING'
                           and (content <> '' or clean_text is not null)
                        """)
                .param("cutoff", Timestamp.from(now.minus(properties.rawContent())))
                .update();
    }
}
