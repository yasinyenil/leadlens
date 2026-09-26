package dev.leadlens.organization.internal;

import dev.leadlens.shared.retention.RetentionProperties;
import dev.leadlens.shared.retention.RetentionTask;
import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** docs/07: {@code JOB_POSTING} signals are deleted 18 months after the posting; scoring stopped counting them long before. */
@Service
@Transactional
class JobPostingRetention implements RetentionTask {

    private final JdbcClient jdbc;
    private final RetentionProperties properties;

    JobPostingRetention(JdbcClient jdbc, RetentionProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @Override
    public String name() {
        return "signal.JOB_POSTING";
    }

    @Override
    public int apply(Instant now) {
        return jdbc.sql("delete from signal where type = 'JOB_POSTING' and occurred_at < :cutoff")
                .param("cutoff", Timestamp.from(now.minus(properties.jobPostings())))
                .update();
    }
}
