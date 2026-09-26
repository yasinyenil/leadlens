package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.CampaignTaxonomies;
import dev.leadlens.shared.Uuids;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The {@code taxonomy_category} rows of docs/07. */
@Repository
class TaxonomyRepository {

    private final JdbcClient jdbc;

    TaxonomyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<CampaignTaxonomies.Category> findAll(UUID campaignId) {
        return jdbc.sql("""
                        select id, campaign_id, code, label, description
                          from taxonomy_category
                         where campaign_id = :campaignId
                         order by code
                        """)
                .param("campaignId", campaignId)
                .query((rs, rowNum) -> category(rs))
                .list();
    }

    List<CampaignTaxonomies.Category> findByIds(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        select id, campaign_id, code, label, description
                          from taxonomy_category
                         where id in (:ids)
                        """)
                .param("ids", ids)
                .query((rs, rowNum) -> category(rs))
                .list();
    }

    private static CampaignTaxonomies.Category category(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new CampaignTaxonomies.Category(
                rs.getObject("id", UUID.class),
                rs.getObject("campaign_id", UUID.class),
                rs.getString("code"),
                rs.getString("label"),
                rs.getString("description"));
    }

    /** Inserts a category or, for a code the campaign already has, updates its label and description in place. */
    void upsert(UUID campaignId, String code, String label, String description) {
        jdbc.sql("""
                        insert into taxonomy_category (id, campaign_id, code, label, description)
                        values (:id, :campaignId, :code, :label, :description)
                        on conflict (campaign_id, code) do update
                           set label = excluded.label, description = excluded.description
                        """)
                .param("id", Uuids.v7())
                .param("campaignId", campaignId)
                .param("code", code)
                .param("label", label)
                .param("description", description)
                .update();
    }

    /** Removes the categories whose code is not kept; their classifications go with them (on delete cascade). */
    void deleteAllExcept(UUID campaignId, Set<String> keptCodes) {
        if (keptCodes.isEmpty()) {
            jdbc.sql("delete from taxonomy_category where campaign_id = :campaignId")
                    .param("campaignId", campaignId)
                    .update();
            return;
        }
        jdbc.sql("delete from taxonomy_category where campaign_id = :campaignId and code not in (:codes)")
                .param("campaignId", campaignId)
                .param("codes", keptCodes)
                .update();
    }
}
