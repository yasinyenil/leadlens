package dev.leadlens.compliance.internal;

import org.jobrunr.scheduling.JobScheduler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Registers the {@link RetentionJob} daily at 03:30, after the rescoring of 02:40 (docs/02). Not in tests. */
@Component
@ConditionalOnProperty(name = "jobrunr.background-job-server.enabled", havingValue = "true", matchIfMissing = true)
class RetentionSchedule {

    private final JobScheduler jobs;
    private final RetentionJob job;

    RetentionSchedule(JobScheduler jobs, RetentionJob job) {
        this.jobs = jobs;
        this.job = job;
    }

    @EventListener(ApplicationReadyEvent.class)
    void register() {
        jobs.scheduleRecurrently("apply-retention", "30 3 * * *", () -> job.run());
    }
}
