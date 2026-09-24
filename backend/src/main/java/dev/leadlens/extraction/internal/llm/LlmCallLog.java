package dev.leadlens.extraction.internal.llm;

import dev.leadlens.extraction.llm.LlmCall;
import java.util.OptionalDouble;
import org.jspecify.annotations.Nullable;

/**
 * Writes the {@code llm_call} audit trail (docs/07) and reads back the aggregates for {@code /api/v1/system/llm}.
 * An interface so unit tests can record calls without a database.
 */
interface LlmCallLog {

    void record(
            LlmCall call,
            String model,
            long latencyMs,
            boolean success,
            @Nullable Integer inputTokens,
            @Nullable Integer outputTokens,
            @Nullable String validationErrors);

    /** Mean latency of successful calls in the last 24 h. */
    OptionalDouble averageLatencyMsLast24h();

    /** Number of calls logged in the last 24 h. */
    long countLast24h();
}
