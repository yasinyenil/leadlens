package dev.leadlens.extraction.llm;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Response of {@code GET /api/v1/system/llm} (docs/10).
 *
 * @param profile active LLM profile, e.g. "small" (docs/04)
 * @param chatModel chat/extraction model of that profile
 * @param embeddingModel embedding model of that profile
 * @param available whether the runtime answered
 * @param installedModels models the runtime reports, empty when it is unreachable
 * @param averageLatencyMs mean latency of successful calls in the last 24 h, null when there were none
 * @param callsLast24h number of calls logged in the last 24 h
 * @param detail error message when {@code available} is false
 */
public record LlmStatus(
        String profile,
        String chatModel,
        String embeddingModel,
        boolean available,
        List<String> installedModels,
        @Nullable Double averageLatencyMs,
        long callsLast24h,
        @Nullable String detail) {}
