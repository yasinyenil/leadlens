package dev.leadlens.collection.spi;

import dev.leadlens.campaign.RegionType;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Everything a connector needs for one run, passed in as data: a connector never reads campaign tables itself
 * (ADR-0012).
 *
 * @param osmTags approved keywords of kind OSM_TAG, e.g. {@code building=warehouse} (docs/09 §3)
 * @param seedTerms approved SEED and EXPANDED terms, matched against the OSM {@code name} tag
 */
public record CampaignRunContext(UUID campaignId, Region region, List<String> osmTags, List<String> seedTerms) {

    public CampaignRunContext {
        osmTags = List.copyOf(osmTags);
        seedTerms = List.copyOf(seedTerms);
    }

    /**
     * The campaign's search area.
     *
     * @param adminCode ISO 3166-2 code for ADMIN_AREA, e.g. DE-NW
     */
    public record Region(
            RegionType type,
            @Nullable String adminCode,
            @Nullable Double centerLatitude,
            @Nullable Double centerLongitude,
            @Nullable Integer radiusKm) {

        public static Region adminArea(String isoCode) {
            return new Region(RegionType.ADMIN_AREA, isoCode, null, null, null);
        }

        public static Region radius(double latitude, double longitude, int radiusKm) {
            return new Region(RegionType.RADIUS, null, latitude, longitude, radiusKm);
        }
    }
}
