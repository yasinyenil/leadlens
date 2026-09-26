package dev.leadlens.scoring.internal;

import dev.leadlens.campaign.CampaignScoring;
import dev.leadlens.campaign.CampaignScoring.Point;
import dev.leadlens.organization.OrganizationFacts;
import dev.leadlens.scoring.LeadScorer;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads the facts from {@code organization} and {@code campaign} and applies {@link ScoreModel}. */
@Service
class ScoringService implements LeadScorer {

    private final CampaignScoring campaigns;
    private final OrganizationFacts organizations;
    private final Clock clock = Clock.systemUTC();

    ScoringService(CampaignScoring campaigns, OrganizationFacts organizations) {
        this.campaigns = campaigns;
        this.organizations = organizations;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Scored> score(UUID campaignId, UUID organizationId) {
        Optional<CampaignScoring.Profile> profile = campaigns.profile(campaignId);
        if (profile.isEmpty()) {
            return Optional.empty();
        }
        return organizations.of(organizationId, campaignId).map(facts -> {
            List<Point> points = facts.sites().stream()
                    .map(site -> new Point(site.latitude(), site.longitude()))
                    .toList();
            CampaignScoring.RegionMatch region = campaigns.locate(campaignId, points, ScoreModel.REGION_BUFFER_METERS);
            return new Scored(
                    facts.organizationId(),
                    ScoreModel.score(facts, region, profile.get().weights(), clock.instant()));
        });
    }
}
