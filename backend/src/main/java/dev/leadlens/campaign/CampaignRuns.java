package dev.leadlens.campaign;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * How a run reports back. {@code collection} does the work and calls this when it is finished, so the run history
 * of docs/10 lives with the campaign rather than being reassembled from source runs.
 */
public interface CampaignRuns {

    /**
     * Closes a run.
     *
     * @param outcomes one entry per source that was attempted
     */
    void finish(UUID runId, List<SourceOutcome> outcomes, @Nullable String error);

    /** @param error the failure message when {@code status} is FAILED, so the UI can show what went wrong */
    record SourceOutcome(
            SourceType source,
            String status,
            int fetched,
            int stored,
            @Nullable String error) {}
}
