package dev.leadlens.collection.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * The same as the campaign side (S3-14) for {@code source_run}: a source left RUNNING by a restart would otherwise
 * show as still collecting for ever on the dashboard.
 */
@Component
class InterruptedSourceRunRecovery {

    private static final Logger log = LoggerFactory.getLogger(InterruptedSourceRunRecovery.class);
    private static final String REASON = "The application was restarted while this source was collecting";

    private final SourceRunRepository runs;

    InterruptedSourceRunRecovery(SourceRunRepository runs) {
        this.runs = runs;
    }

    @EventListener(ApplicationReadyEvent.class)
    void failSourceRunsLeftOverByARestart() {
        int leftOver = runs.failInterrupted(REASON);
        if (leftOver > 0) {
            log.warn("{} source run(s) were interrupted by a restart and are now marked FAILED", leftOver);
        }
    }
}
