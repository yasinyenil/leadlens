package dev.leadlens.campaign;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * What {@code scoring} needs to know about a campaign (docs/09 §7): its weights and where its region is. The polygon
 * itself never leaves this module; the question "how far is this point from the region" is answered here, in PostGIS.
 */
public interface CampaignScoring {

    /** @return empty when the campaign does not exist */
    Optional<Profile> profile(UUID campaignId);

    /**
     * Where the nearest of these points lies relative to the campaign's region.
     *
     * @param bufferMeters how far outside the region still counts as {@link RegionMatch#NEAR}
     */
    RegionMatch locate(UUID campaignId, List<Point> points, double bufferMeters);

    /** The campaigns whose leads are rescored at night: ACTIVE ones. */
    List<UUID> activeCampaignIds();

    /**
     * @param weights {@code campaign.scoring_weights}: component code to maximum points. Components missing from it
     *     keep their default, so an empty object means the model of docs/09 §7 as written
     */
    record Profile(UUID campaignId, CampaignStatus status, Map<String, Integer> weights) {

        public Profile {
            weights = Map.copyOf(weights);
        }
    }

    record Point(double latitude, double longitude) {}

    enum RegionMatch {
        INSIDE,
        NEAR,
        OUTSIDE,
        /** the campaign has no region polygon or there is no point to compare */
        UNKNOWN
    }
}
