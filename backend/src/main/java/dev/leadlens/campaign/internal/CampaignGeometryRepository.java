package dev.leadlens.campaign.internal;

import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The PostGIS side of a campaign. Keeping the geometry here means the buffer and the GeoJSON parsing happen in the
 * database, which is both faster and the only place that knows how to do them correctly on a geography.
 */
@Repository
class CampaignGeometryRepository {

    private final JdbcClient jdbc;

    CampaignGeometryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** ADMIN_AREA: the Bundesland polygon from regions-de.geojson. */
    void setAdminAreaRegion(UUID campaignId, String geoJson) {
        jdbc.sql("""
                        update campaign
                           set region_center = null,
                               region_radius_km = null,
                               region_polygon = st_multi(st_geomfromgeojson(:geojson))::geography
                         where id = :id
                        """).param("geojson", geoJson).param("id", campaignId).update();
    }

    /** RADIUS: the polygon is the buffer around the centre, so every query can use one column (docs/07). */
    void setRadiusRegion(UUID campaignId, double latitude, double longitude, int radiusKm) {
        jdbc.sql("""
                        update campaign
                           set region_center = st_point(:lon, :lat, 4326)::geography,
                               region_radius_km = :radiusKm,
                               region_polygon = st_multi(
                                   st_buffer(st_point(:lon, :lat, 4326)::geography, :radiusMeters)::geometry
                               )::geography
                         where id = :id
                        """)
                .param("lon", longitude)
                .param("lat", latitude)
                .param("radiusKm", radiusKm)
                .param("radiusMeters", radiusKm * 1000d)
                .param("id", campaignId)
                .update();
    }

    /** Centre of a RADIUS campaign, for the response and the map. */
    Optional<Centre> findCentre(UUID campaignId) {
        return jdbc.sql("""
                        select st_y(region_center::geometry) as lat, st_x(region_center::geometry) as lon
                          from campaign
                         where id = :id and region_center is not null
                        """)
                .param("id", campaignId)
                .query((rs, rowNum) -> new Centre(rs.getDouble("lat"), rs.getDouble("lon")))
                .optional();
    }

    /** Area of the resolved region in square kilometres; used by tests and later by the run planner. */
    @Nullable Double regionAreaSquareKm(UUID campaignId) {
        return jdbc.sql("select st_area(region_polygon) / 1000000 from campaign where id = :id")
                .param("id", campaignId)
                .query(Double.class)
                .optional()
                .orElse(null);
    }

    record Centre(double latitude, double longitude) {}
}
