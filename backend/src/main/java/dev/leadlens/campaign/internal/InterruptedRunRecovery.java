package dev.leadlens.campaign.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Closes runs that a restart interrupted (S3-14).
 *
 * <p>A campaign run ends when the thread that owns it writes its result. Stop the application in the middle and the
 * row stays RUNNING forever; the unique partial index on {@code campaign_run} then answers 409 for every new run of
 * that campaign, and the dashboard shows a run that will never finish.
 *
 * <p>{@code @EventListener(ApplicationReadyEvent.class)} ≈ subscribing to the host's "started" callback in .NET: it
 * runs once, after the context is up and the database is migrated.
 */
@Component
class InterruptedRunRecovery {

    private static final Logger log = LoggerFactory.getLogger(InterruptedRunRecovery.class);
    private static final String REASON = "The application was restarted while this run was in progress";

    private final CampaignRunRepository runs;

    InterruptedRunRecovery(CampaignRunRepository runs) {
        this.runs = runs;
    }

    @EventListener(ApplicationReadyEvent.class)
    void failRunsLeftOverByARestart() {
        int leftOver = runs.failInterrupted(REASON);
        if (leftOver > 0) {
            log.warn("{} campaign run(s) were interrupted by a restart and are now marked FAILED", leftOver);
        }
    }
}
