package dev.leadlens.shared.internal.web;

import dev.leadlens.shared.internal.web.WorkStatus.JobKindStatus;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /api/v1/system/work} (docs/10): what the application is doing at this moment (S3-16).
 *
 * <p>A campaign run finishes as soon as the sources have been fetched, but the leads keep arriving for hours after
 * that: the websites are crawled, their legal notices are read by the local model one at a time, companies are
 * resolved and scored. Without this endpoint that work was invisible and the UI looked broken.
 */
@RestController
class WorkStatusController {

    /** Enough to see what the workers are on; the JobRunr dashboard on port 8000 has the full picture. */
    private static final int RUNNING_LIMIT = 20;

    private final WorkStatusRepository work;

    WorkStatusController(WorkStatusRepository work) {
        this.work = work;
    }

    @GetMapping("/api/v1/system/work")
    @Operation(
            operationId = "workStatus",
            summary = "Background work in progress: jobs per kind, what is running, and the queue of records.",
            description = "Meant to be polled by the dashboard every few seconds. Counts come from the job store and "
                    + "the event registry, so they describe the whole application, not one campaign.")
    WorkStatus work() {
        List<JobKindStatus> jobs = work.jobsByKind().stream()
                // A kind whose only jobs succeeded long ago says nothing about what is happening now.
                .filter(WorkStatusController::isWorthShowing)
                .toList();
        WorkStatusRepository.Queue queue = work.queuedRecords();
        return new WorkStatus(jobs, queue.waiting(), queue.oldest(), work.running(RUNNING_LIMIT));
    }

    private static boolean isWorthShowing(JobKindStatus kind) {
        return kind.enqueued() > 0
                || kind.scheduled() > 0
                || kind.processing() > 0
                || kind.failedLastDay() > 0
                || kind.succeededLastDay() > 0;
    }
}
