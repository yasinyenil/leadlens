package dev.leadlens.lead.internal;

import org.jobrunr.scheduling.JobScheduler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Registers the {@link RescoringJob} at 02:40, before the retention job of 03:30 (docs/02). Not in tests. */
@Component
@ConditionalOnProperty(name = "jobrunr.background-job-server.enabled", havingValue = "true", matchIfMissing = true)
class RescoringSchedule {

    private final JobScheduler jobs;
    private final RescoringJob job;

    RescoringSchedule(JobScheduler jobs, RescoringJob job) {
        this.jobs = jobs;
        this.job = job;
    }

    @EventListener(ApplicationReadyEvent.class)
    void register() {
        jobs.scheduleRecurrently("rescore-leads", "40 2 * * *", () -> job.run());
    }
}
