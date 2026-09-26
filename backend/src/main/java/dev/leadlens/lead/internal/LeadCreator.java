package dev.leadlens.lead.internal;

import dev.leadlens.organization.OrganizationSearch;
import dev.leadlens.organization.OrganizationUpserted;
import dev.leadlens.shared.Uuids;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Every organization a campaign finds becomes a lead of that campaign (docs/07).
 *
 * <p>The row starts at 0, never scored ({@code last_scored_at = -infinity}); the score of docs/09 §7 arrives with
 * {@code LeadScored} from the same sighting, in whichever order the two listeners run (S2-06). Whichever comes first
 * creates the row, and a real score always wins over the placeholder.
 */
@Component
class LeadCreator {

    private static final Logger log = LoggerFactory.getLogger(LeadCreator.class);

    private final JdbcClient jdbc;
    private final OrganizationSearch organizations;

    LeadCreator(JdbcClient jdbc, OrganizationSearch organizations) {
        this.jdbc = jdbc;
        this.organizations = organizations;
    }

    /**
     * A sighting can be handled after a person merged its organization away (S2-05); the lead then belongs to the
     * survivor, where {@link LeadMerger} would have put it.
     */
    @ApplicationModuleListener
    void on(OrganizationUpserted event) {
        int inserted = jdbc.sql("""
                        insert into lead (id, campaign_id, organization_id, score, score_breakdown,
                                          first_seen_at, last_scored_at)
                        values (:id, :campaignId, :organizationId, 0, '[]'::jsonb, now(), '-infinity')
                        on conflict (campaign_id, organization_id) do nothing
                        """)
                .param("id", Uuids.v7())
                .param("campaignId", event.campaignId())
                .param("organizationId", organizations.current(event.organizationId()))
                .update();
        if (inserted > 0) {
            log.debug("Campaign {} has a new lead {}", event.campaignId(), event.organizationId());
        }
    }
}
