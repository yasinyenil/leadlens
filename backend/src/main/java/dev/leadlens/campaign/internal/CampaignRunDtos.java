package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.SourceType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Request and response records of the run and keyword endpoints (docs/10). */
final class CampaignRunDtos {

    private CampaignRunDtos() {}

    /** @param status RUNNING, SUCCEEDED, PARTIAL or FAILED */
    @Schema(name = "CampaignRun")
    record CampaignRunView(
            UUID id,
            UUID campaignId,
            String status,
            String triggeredBy,
            Instant startedAt,
            @Nullable Instant finishedAt,
            List<SourceOutcomeView> outcomes,
            @Nullable String error) {}

    /** What one source produced. {@code stored} counts documents that were new; a re-run of an unchanged site is 0. */
    @Schema(name = "SourceOutcome")
    record SourceOutcomeView(
            SourceType source,
            String status,
            int fetched,
            int stored,
            @Nullable String error) {}

    /**
     * One search term.
     *
     * @param kind SEED, EXPANDED, OSM_TAG or NEGATIVE (docs/07)
     * @param approved only approved terms are ever sent to a source (docs/09 §3)
     */
    @Schema(name = "CampaignKeyword")
    record KeywordView(
            @NotBlank @Size(max = 200) String term,
            @Nullable @Size(max = 8) String language,
            @NotBlank String kind,
            boolean approved) {}

    /** PUT body: the complete list, because that is what the wizard shows and edits. */
    @Schema(name = "SaveCampaignKeywords")
    record SaveKeywords(@NotNull List<@jakarta.validation.Valid KeywordView> keywords) {}
}
