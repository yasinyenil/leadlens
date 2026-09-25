package dev.leadlens.campaign.internal;

import dev.leadlens.shared.Uuids;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The {@code campaign_keyword} rows of docs/07: what a campaign searches for, and what the user has approved. */
@Repository
class CampaignKeywordRepository {

    private final JdbcClient jdbc;

    CampaignKeywordRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<Keyword> findAll(UUID campaignId) {
        return jdbc.sql("""
                        select term, language, kind, approved
                          from campaign_keyword
                         where campaign_id = :campaignId
                         order by kind, term
                        """)
                .param("campaignId", campaignId)
                .query((rs, rowNum) -> new Keyword(
                        rs.getString("term"),
                        rs.getString("language"),
                        rs.getString("kind"),
                        rs.getBoolean("approved")))
                .list();
    }

    /** @return the approved terms of one kind, which is what a run is allowed to use (docs/09 §3) */
    List<String> findApproved(UUID campaignId, String... kinds) {
        return jdbc.sql("""
                        select term
                          from campaign_keyword
                         where campaign_id = :campaignId and approved = true and kind in (:kinds)
                         order by term
                        """)
                .param("campaignId", campaignId)
                .param("kinds", List.of(kinds))
                .query(String.class)
                .list();
    }

    /**
     * Replaces the whole list, because the endpoint is a PUT: what the user sees in the wizard is the complete set,
     * and a merge would silently keep terms they removed.
     */
    void replaceAll(UUID campaignId, List<Keyword> keywords) {
        jdbc.sql("delete from campaign_keyword where campaign_id = :campaignId")
                .param("campaignId", campaignId)
                .update();
        for (Keyword keyword : keywords) {
            jdbc.sql("""
                            insert into campaign_keyword (id, campaign_id, term, language, kind, approved)
                            values (:id, :campaignId, :term, :language, :kind, :approved)
                            on conflict (campaign_id, term, kind) do update set approved = excluded.approved
                            """)
                    .param("id", Uuids.v7())
                    .param("campaignId", campaignId)
                    .param("term", keyword.term())
                    .param("language", keyword.language())
                    .param("kind", keyword.kind())
                    .param("approved", keyword.approved())
                    .update();
        }
    }

    record Keyword(String term, String language, String kind, boolean approved) {}
}
