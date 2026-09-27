package dev.leadlens.campaign;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What a campaign is asking to be collected. Read-only, and the only way another module learns about a campaign
 * (docs/02).
 */
public interface CampaignPlans {

    /** @return empty when the campaign does not exist */
    Optional<RunPlan> find(UUID campaignId);

    /**
     * @param osmTags approved keywords of kind OSM_TAG, e.g. {@code building=warehouse}
     * @param seedTerms approved SEED and EXPANDED terms, matched against the OSM {@code name} tag
     * @param negativeTerms approved NEGATIVE terms; whatever carries one of them in its name is left out
     * @param runnable false when the campaign is archived or paused, or has nothing approved to search for
     */
    record RunPlan(
            UUID campaignId,
            String name,
            CampaignStatus status,
            List<SourceType> sources,
            RegionType regionType,
            @Nullable String regionCode,
            @Nullable Double centerLatitude,
            @Nullable Double centerLongitude,
            @Nullable Integer radiusKm,
            List<String> osmTags,
            List<String> seedTerms,
            List<String> negativeTerms) {

        public RunPlan {
            sources = List.copyOf(sources);
            osmTags = List.copyOf(osmTags);
            seedTerms = List.copyOf(seedTerms);
            negativeTerms = List.copyOf(negativeTerms);
        }

        public boolean runnable() {
            return status == CampaignStatus.ACTIVE && !sources.isEmpty() && hasSomethingToSearchFor();
        }

        /**
         * A campaign with no approved keyword would build an Overpass query that matches every named thing in the
         * Bundesland. That is not a lead list, it is a denial of service against a volunteer-run API (docs/08).
         */
        public boolean hasSomethingToSearchFor() {
            return !osmTags.isEmpty() || !seedTerms.isEmpty();
        }
    }
}
