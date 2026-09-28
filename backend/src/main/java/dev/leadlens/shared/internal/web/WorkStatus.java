package dev.leadlens.shared.internal.web;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What the application is working on right now (S3-16), the answer to "the run says SUCCEEDED, so why do the leads
 * keep trickling in?": a run only collects documents, and everything after it — crawling company websites, reading
 * their legal notices with the local model, resolving companies, scoring — happens afterwards in the background.
 *
 * @param jobs background jobs by state, the crawls and the readings
 * @param queuedRecords documents and organizations waiting for a listener (the event registry of docs/02)
 * @param oldestQueuedRecord when the oldest of them was published, so a queue that no longer moves is visible
 */
@Schema(name = "WorkStatus")
public record WorkStatus(
        List<JobKindStatus> jobs,
        long queuedRecords,
        @Nullable Instant oldestQueuedRecord,
        List<RunningJob> running) {

    /**
     * One kind of background job.
     *
     * @param kind a stable key the UI translates, e.g. {@code WEBSITE_CRAWL}
     * @param enqueued waiting for a free worker
     * @param scheduled queued for later, including the retry of a job that failed once
     * @param processing running right now
     * @param failedLastDay jobs that gave up in the last 24 hours
     * @param succeededLastDay finished in the last 24 hours
     */
    @Schema(name = "JobKindStatus")
    public record JobKindStatus(
            String kind, long enqueued, long scheduled, long processing, long failedLastDay, long succeededLastDay) {}

    /**
     * One job that is running at this moment.
     *
     * @param kind the same key as in {@link JobKindStatus}
     * @param since when this job was last touched, which for a running job is when it started
     */
    @Schema(name = "RunningJob")
    public record RunningJob(String kind, Instant since) {}
}
