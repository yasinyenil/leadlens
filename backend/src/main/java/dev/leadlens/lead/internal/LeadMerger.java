package dev.leadlens.lead.internal;

import dev.leadlens.organization.OrganizationsMerged;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Moves leads when two organizations are merged (S2-05). Within a campaign a company is one lead, so where both had
 * one, the survivor's lead stays, the other's activities join it, and the better status and earlier first sighting are
 * kept. The notes a person wrote are never lost.
 */
@Component
class LeadMerger {

    private final JdbcClient jdbc;
    private final RescoringService rescoring;

    LeadMerger(JdbcClient jdbc, RescoringService rescoring) {
        this.jdbc = jdbc;
        this.rescoring = rescoring;
    }

    @ApplicationModuleListener
    void on(OrganizationsMerged event) {
        String[] statements = {
            // both had a lead in the same campaign: keep the survivor's, with the merged one's history
            """
            update lead_activity a set lead_id = s.id
              from lead m, lead s
             where a.lead_id = m.id
               and m.organization_id = :merged and s.organization_id = :survivor and s.campaign_id = m.campaign_id
            """,
            """
            update lead s
               set first_seen_at = least(s.first_seen_at, m.first_seen_at),
                   status = case when s.status = 'NEW' then m.status else s.status end
              from lead m
             where m.organization_id = :merged and s.organization_id = :survivor and s.campaign_id = m.campaign_id
            """,
            """
            delete from lead m
             using lead s
             where m.organization_id = :merged and s.organization_id = :survivor and s.campaign_id = m.campaign_id
            """,
            // only the merged one had a lead in that campaign: it becomes the survivor's
            "update lead set organization_id = :survivor where organization_id = :merged",
        };
        for (String sql : statements) {
            jdbc.sql(sql)
                    .param("survivor", event.survivor())
                    .param("merged", event.merged())
                    .update();
        }
        // the survivor now has both records' sites, contacts and signals (S2-06)
        rescoring.rescoreOrganization(event.survivor());
    }
}
