package dev.leadlens.organization.internal;

import java.util.UUID;
import org.jobrunr.scheduling.JobScheduler;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Production dispatch: the extraction becomes a JobRunr job, so the event listener commits at once instead of holding
 * a transaction open for the length of an LLM call (S3-15). {@code JobScheduler.enqueue} ≈ Hangfire's
 * {@code BackgroundJob.Enqueue}.
 */
@Component
@ConditionalOnProperty(name = "jobrunr.background-job-server.enabled", havingValue = "true", matchIfMissing = true)
class JobRunrExtractionDispatcher implements ExtractionDispatcher {

    private final JobScheduler jobs;
    private final WebsiteExtractionJob job;

    JobRunrExtractionDispatcher(JobScheduler jobs, WebsiteExtractionJob job) {
        this.jobs = jobs;
        this.job = job;
    }

    @Override
    public void dispatch(UUID documentId, UUID campaignId) {
        jobs.enqueue(() -> job.extract(documentId, campaignId));
    }
}
