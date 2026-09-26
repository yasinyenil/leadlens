package dev.leadlens.organization.internal;

import org.jobrunr.scheduling.JobScheduler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Registers the {@link GeocodingJob} every 15 minutes. With the default batch of 100 at 1 request/s a run takes under
 * two minutes, which keeps us far inside Nominatim's usage policy. Not in tests.
 */
@Component
@ConditionalOnProperty(name = "jobrunr.background-job-server.enabled", havingValue = "true", matchIfMissing = true)
class GeocodingSchedule {

    private final JobScheduler jobs;
    private final GeocodingJob job;

    GeocodingSchedule(JobScheduler jobs, GeocodingJob job) {
        this.jobs = jobs;
        this.job = job;
    }

    @EventListener(ApplicationReadyEvent.class)
    void register() {
        jobs.scheduleRecurrently("geocode-locations", "*/15 * * * *", () -> job.run());
    }
}
