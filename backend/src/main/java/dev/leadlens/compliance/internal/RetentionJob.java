package dev.leadlens.compliance.internal;

import java.time.Instant;
import org.jobrunr.jobs.annotations.Job;
import org.springframework.stereotype.Component;

/** The nightly retention run of docs/07. Public because JobRunr calls it by reflection. */
@Component
public class RetentionJob {

    private final RetentionService retention;

    RetentionJob(RetentionService retention) {
        this.retention = retention;
    }

    @Job(name = "Apply the retention rules")
    public void run() {
        retention.run(Instant.now());
    }
}
