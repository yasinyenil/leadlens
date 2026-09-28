package dev.leadlens.lead.internal;

import dev.leadlens.campaign.CampaignPlans;
import dev.leadlens.lead.internal.LeadDtos.CampaignStats;
import dev.leadlens.lead.internal.LeadDtos.DayCount;
import dev.leadlens.lead.internal.LeadDtos.StatusCount;
import dev.leadlens.shared.api.ResourceNotFoundException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The KPIs of the dashboard (docs/11, S2-07): one snapshot, read in one transaction so the numbers agree. */
@Service
@Transactional(readOnly = true)
class LeadStatsService {

    /** The pipeline of docs/01 in order; LOST and DISQUALIFIED end it. */
    static final List<String> STATUSES = List.of("NEW", "QUALIFIED", "CONTACTED", "WON", "LOST", "DISQUALIFIED");

    static final int DAYS = 30;

    private final LeadStatsRepository stats;
    private final CampaignPlans campaigns;

    LeadStatsService(LeadStatsRepository stats, CampaignPlans campaigns) {
        this.stats = stats;
        this.campaigns = campaigns;
    }

    /** @param campaignId null for the overall view across every campaign (S3-16) */
    CampaignStats of(@Nullable UUID campaignId) {
        if (campaignId != null && campaigns.find(campaignId).isEmpty()) {
            throw new ResourceNotFoundException("No campaign " + campaignId);
        }
        LeadStatsRepository.Totals totals = stats.totals(campaignId);
        Map<String, Integer> byStatus = stats.byStatus(campaignId);
        return new CampaignStats(
                totals.total(),
                totals.newLast7Days(),
                totals.qualified(),
                totals.scored(),
                totals.averageScore(),
                STATUSES.stream()
                        .map(status -> new StatusCount(status, byStatus.getOrDefault(status, 0)))
                        .toList(),
                stats.newPerDay(campaignId, DAYS).stream()
                        .map(day -> new DayCount(day.date(), day.count()))
                        .toList());
    }
}
