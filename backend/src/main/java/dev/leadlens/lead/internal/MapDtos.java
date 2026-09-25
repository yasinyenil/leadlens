package dev.leadlens.lead.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The lightweight GeoJSON of docs/10. Modelled as records rather than a free-form map so the OpenAPI contract, and
 * with it the generated client, knows what comes back.
 */
final class MapDtos {

    private MapDtos() {}

    @Schema(name = "LeadMap", description = "GeoJSON FeatureCollection of the leads that have coordinates.")
    record FeatureCollection(String type, List<Feature> features, boolean truncated) {

        static FeatureCollection of(List<Feature> features, boolean truncated) {
            return new FeatureCollection("FeatureCollection", features, truncated);
        }
    }

    @Schema(name = "LeadMapFeature")
    record Feature(String type, PointGeometry geometry, Properties properties) {

        static Feature of(PointGeometry geometry, Properties properties) {
            return new Feature("Feature", geometry, properties);
        }
    }

    /** @param coordinates GeoJSON order: longitude first, then latitude (RFC 7946) */
    @Schema(name = "LeadMapGeometry")
    record PointGeometry(String type, List<Double> coordinates) {

        static PointGeometry of(double latitude, double longitude) {
            return new PointGeometry("Point", List.of(longitude, latitude));
        }
    }

    /** @param score 0 until the scoring of S2-06; the marker colour reads it */
    @Schema(name = "LeadMapProperties")
    record Properties(
            UUID organizationId, String name, @Nullable String city, int score, String status) {}
}
