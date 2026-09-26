package dev.leadlens.collection.internal.web;

import java.net.URI;
import java.util.UUID;
import org.jobrunr.scheduling.JobScheduler;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Production dispatch: the crawl becomes a JobRunr job, so it survives a restart and does not block the caller
 * (ADR-0003). {@code JobScheduler.enqueue} ≈ Hangfire's {@code BackgroundJob.Enqueue}.
 */
@Component
@ConditionalOnProperty(name = "jobrunr.background-job-server.enabled", havingValue = "true", matchIfMissing = true)
class JobRunrCrawlDispatcher implements CrawlDispatcher {

    private final JobScheduler jobs;
    private final WebsiteCrawlJob job;

    JobRunrCrawlDispatcher(JobScheduler jobs, WebsiteCrawlJob job) {
        this.jobs = jobs;
        this.job = job;
    }

    @Override
    public void dispatch(@Nullable UUID organizationId, UUID campaignId, String domain, URI seed) {
        jobs.enqueue(() -> job.crawl(organizationId, campaignId, domain, seed.toString()));
    }
}
