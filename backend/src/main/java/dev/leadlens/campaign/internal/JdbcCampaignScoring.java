package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.CampaignScoring;
import dev.leadlens.campaign.CampaignStatus;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Implements the scoring read API on {@code campaign}; the distance test runs on the geography column. */
@Repository
@Transactional(readOnly = true)
class JdbcCampaignScoring implements CampaignScoring {

    private final JdbcClient jdbc;
    private final ObjectMapper json = new ObjectMapper();

    JdbcCampaignScoring(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Profile> profile(UUID campaignId) {
        return jdbc.sql("select status, scoring_weights::text as weights from campaign where id = :id")
                .param("id", campaignId)
                .query((rs, rowNum) -> new Profile(
                        campaignId, CampaignStatus.valueOf(rs.getString("status")), weights(rs.getString("weights"))))
                .optional();
    }

    @Override
    public RegionMatch locate(UUID campaignId, List<Point> points, double bufferMeters) {
        if (points.isEmpty()) {
            return RegionMatch.UNKNOWN;
        }
        // one multipoint, so the polygon is read once however many sites the organization has
        String wkt = points.stream()
                .map(p -> p.longitude() + " " + p.latitude())
                .reduce((a, b) -> a + "," + b)
                .map(coordinates -> "SRID=4326;MULTIPOINT(" + coordinates + ")")
                .orElseThrow();
        return jdbc.sql("""
                        select case
                                 when c.region_polygon is null then 'UNKNOWN'
                                 when st_intersects(c.region_polygon, p.geog) then 'INSIDE'
                                 when st_dwithin(c.region_polygon, p.geog, :buffer) then 'NEAR'
                                 else 'OUTSIDE'
                               end
                          from campaign c, (select cast(:points as geography) as geog) p
                         where c.id = :id
                        """)
                .param("id", campaignId)
                .param("points", wkt)
                .param("buffer", bufferMeters)
                .query(String.class)
                .optional()
                .map(RegionMatch::valueOf)
                .orElse(RegionMatch.UNKNOWN);
    }

    @Override
    public List<UUID> activeCampaignIds() {
        return jdbc.sql("select id from campaign where status = 'ACTIVE' order by created_at")
                .query(UUID.class)
                .list();
    }

    /** Unknown keys and non-numbers are ignored rather than failing a score over a typo in the JSON. */
    private Map<String, Integer> weights(String text) {
        Map<String, Integer> weights = new LinkedHashMap<>();
        JsonNode node = json.readTree(text);
        node.properties().forEach(entry -> {
            if (entry.getValue().isNumber()) {
                weights.put(entry.getKey(), entry.getValue().asInt());
            }
        });
        return weights;
    }
}
