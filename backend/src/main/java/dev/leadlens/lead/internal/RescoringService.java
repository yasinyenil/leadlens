package dev.leadlens.lead.internal;

import dev.leadlens.campaign.CampaignScoring;
import dev.leadlens.scoring.LeadScorer;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Scores leads again without waiting for an event (docs/09 §7): every lead of every active campaign at night, because
 * signals age out of their window and nothing else would notice; and the survivor's leads after a merge.
 *
 * <p>Not one transaction for the whole run: each lead is saved on its own, so a failure halfway loses nothing that
 * was already done and a long run holds no locks.
 */
@Service
class RescoringService {

    private static final Logger log = LoggerFactory.getLogger(RescoringService.class);

    private final CampaignScoring campaigns;
    private final LeadRepository leads;
    private final LeadScorer scorer;
    private final LeadScoreWriter writer;
    private final Clock clock = Clock.systemUTC();

    RescoringService(CampaignScoring campaigns, LeadRepository leads, LeadScorer scorer, LeadScoreWriter writer) {
        this.campaigns = campaigns;
        this.leads = leads;
        this.scorer = scorer;
        this.writer = writer;
    }

    /** @return how many leads were scored */
    int rescoreActiveCampaigns() {
        int scored = 0;
        for (UUID campaignId : campaigns.activeCampaignIds()) {
            for (UUID organizationId : leads.organizationsOf(campaignId)) {
                scored += rescore(campaignId, organizationId) ? 1 : 0;
            }
        }
        log.info("Rescored {} leads", scored);
        return scored;
    }

    void rescoreOrganization(UUID organizationId) {
        leads.campaignsOf(organizationId).forEach(campaignId -> rescore(campaignId, organizationId));
    }

    private boolean rescore(UUID campaignId, UUID organizationId) {
        Instant scoredAt = clock.instant();
        return scorer.score(campaignId, organizationId)
                .map(scored -> {
                    writer.save(campaignId, scored.organizationId(), scored.score(), scoredAt);
                    return true;
                })
                .orElse(false);
    }
}
