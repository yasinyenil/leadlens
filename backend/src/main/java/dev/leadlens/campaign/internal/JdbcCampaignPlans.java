package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.CampaignPlans;
import dev.leadlens.campaign.CampaignStatus;
import dev.leadlens.campaign.RegionType;
import dev.leadlens.campaign.SourceType;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Implements the module read API: a campaign plus the keywords it has approved. */
@Repository
@Transactional(readOnly = true)
class JdbcCampaignPlans implements CampaignPlans {

    private final JdbcClient jdbc;
    private final CampaignKeywordRepository keywords;

    JdbcCampaignPlans(JdbcClient jdbc, CampaignKeywordRepository keywords) {
        this.jdbc = jdbc;
        this.keywords = keywords;
    }

    @Override
    public Optional<RunPlan> find(UUID campaignId) {
        return jdbc.sql("""
                        select id, name, status, sources, region_type, region_code, region_radius_km,
                               st_y(region_center::geometry) as latitude,
                               st_x(region_center::geometry) as longitude
                          from campaign
                         where id = :id
                        """)
                .param("id", campaignId)
                .query((rs, rowNum) -> new RunPlan(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        CampaignStatus.valueOf(rs.getString("status")),
                        sources(rs.getArray("sources")),
                        RegionType.valueOf(rs.getString("region_type")),
                        rs.getString("region_code"),
                        (Double) rs.getObject("latitude"),
                        (Double) rs.getObject("longitude"),
                        (Integer) rs.getObject("region_radius_km"),
                        keywords.findApproved(campaignId, "OSM_TAG"),
                        keywords.findApproved(campaignId, "SEED", "EXPANDED"),
                        keywords.findApproved(campaignId, "NEGATIVE")))
                .optional();
    }

    private static List<SourceType> sources(java.sql.Array array) throws java.sql.SQLException {
        if (array == null) {
            return List.of();
        }
        return Arrays.stream((Object[]) array.getArray())
                .map(String::valueOf)
                .map(SourceType::valueOf)
                .toList();
    }
}
