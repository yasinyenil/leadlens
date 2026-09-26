package dev.leadlens.shared.retention;

import java.time.Instant;

/**
 * One rule of the retention table in docs/07 (S3-04). Each module implements the rules for its own tables, and
 * {@code compliance}'s retention job runs every implementation once a night. The interface lives in {@code shared}
 * because the job must reach modules that {@code compliance} cannot depend on: {@code organization} and {@code lead}
 * already depend on {@code compliance} (a cycle), and {@code extraction} is a leaf (ADR-0012). ≈ registering several
 * implementations of one interface in .NET DI and resolving {@code IEnumerable<IRetentionTask>}.
 */
public interface RetentionTask {

    /** A stable name for the audit record and the log, e.g. {@code raw_document.content}. */
    String name();

    /**
     * Applies the rule as of {@code now}, in its own transaction.
     *
     * @return the number of rows deleted or emptied
     */
    int apply(Instant now);
}
