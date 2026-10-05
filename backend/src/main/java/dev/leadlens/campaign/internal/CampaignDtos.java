package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.CampaignStatus;
import dev.leadlens.campaign.RegionType;
import dev.leadlens.campaign.SourceType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Request and response records of the campaign API (docs/10). Records ≈ C# records: immutable DTOs. */
final class CampaignDtos {

    private CampaignDtos() {}

    /**
     * Create request. Which region fields are required depends on {@code regionType}, which annotations cannot express
     * on their own, so {@link CampaignService} checks the combination.
     *
     * @param types names of the campaign's types (S3-24); a name that is not a type yet becomes one
     */
    record CreateCampaign(
            @NotBlank @Size(max = 200) String name,
            @Nullable @Size(max = 2000) String description,
            @NotNull RegionType regionType,
            @Nullable String regionCode,
            @Nullable @Min(-90) @Max(90) Double centerLatitude,
            @Nullable @Min(-180) @Max(180) Double centerLongitude,
            @Nullable @Min(1) @Max(300) Integer radiusKm,
            @NotEmpty List<SourceType> sources,
            @Nullable String scheduleCron,
            @Nullable List<String> types) {}

    /**
     * Patch request: every field is optional, null means "leave unchanged" (docs/10 uses PATCH).
     *
     * @param types the complete list of the campaign's types; an empty list removes them all
     */
    record PatchCampaign(
            @Nullable @Size(max = 200) String name,
            @Nullable @Size(max = 2000) String description,
            @Nullable RegionType regionType,
            @Nullable String regionCode,
            @Nullable @Min(-90) @Max(90) Double centerLatitude,
            @Nullable @Min(-180) @Max(180) Double centerLongitude,
            @Nullable @Min(1) @Max(300) Integer radiusKm,
            @Nullable List<SourceType> sources,
            @Nullable String scheduleCron,
            @Nullable CampaignStatus status,
            @Nullable List<String> types) {}

    /**
     * @param scheduleCron standard cron in German time, e.g. {@code 0 2 * * *}; null = manual only (S2-08)
     * @param nextRunAt when the schedule fires next; null when manual only or not ACTIVE
     * @param lastRunAt when the newest run started; null when the campaign has never run (S3-23)
     * @param lastRunFinishedAt when that run ended; null while it is still running
     * @param lastRunStatus RUNNING, SUCCEEDED, PARTIAL or FAILED; RUNNING is how the list sees what is at work
     * @param types what the campaign is sorted by in the list, in alphabetical order (S3-24)
     */
    record CampaignView(
            UUID id,
            String name,
            @Nullable String description,
            RegionType regionType,
            @Nullable String regionCode,
            @Nullable String regionName,
            @Nullable Double centerLatitude,
            @Nullable Double centerLongitude,
            @Nullable Integer radiusKm,
            List<SourceType> sources,
            @Nullable String scheduleCron,
            @Nullable Instant nextRunAt,
            @Nullable Instant lastRunAt,
            @Nullable Instant lastRunFinishedAt,
            @Nullable String lastRunStatus,
            List<String> types,
            CampaignStatus status,
            Instant createdAt,
            Instant updatedAt) {}

    /** One entry of {@code GET /campaigns/regions}: what the wizard offers in the Bundesland dropdown. */
    record RegionView(String code, String name) {}
}
