package dev.leadlens.organization.internal;

import org.jobrunr.scheduling.JobScheduler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Registers the EmbeddingJob as a recurring JobRunr job once the application is up. Not in tests, which disable the
 * background server and call {@link EmbeddingService} directly.
 */
@Component
@ConditionalOnProperty(name = "jobrunr.background-job-server.enabled", havingValue = "true", matchIfMissing = true)
class EmbeddingSchedule {

    private final JobScheduler jobs;
    private final EmbeddingJob job;

    EmbeddingSchedule(JobScheduler jobs, EmbeddingJob job) {
        this.jobs = jobs;
        this.job = job;
    }

    @EventListener(ApplicationReadyEvent.class)
    void register() {
        // Same id every start: JobRunr updates the existing recurring job instead of adding another.
        jobs.scheduleRecurrently("embed-organizations", "*/5 * * * *", () -> job.run());
    }
}
