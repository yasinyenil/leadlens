package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.internal.CampaignRunDtos.CampaignRunView;
import dev.leadlens.campaign.internal.CampaignRunDtos.SourceOutcomeView;
import dev.leadlens.shared.api.ResourceNotFoundException;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Reads campaign runs for the API (docs/10). */
@Service
@Transactional(readOnly = true)
class CampaignRunQuery {

    private final CampaignRunRepository runs;
    private final ObjectMapper json = new ObjectMapper();

    CampaignRunQuery(CampaignRunRepository runs) {
        this.runs = runs;
    }

    CampaignRunView get(UUID runId) {
        return runs.find(runId).map(this::toView).orElseThrow(() -> new ResourceNotFoundException("No run " + runId));
    }

    List<CampaignRunView> history(UUID campaignId, int limit) {
        return runs.findByCampaign(campaignId, limit).stream().map(this::toView).toList();
    }

    /** Across campaigns, newest first: what the dashboard shows while no single campaign is selected (S3-16). */
    List<CampaignRunView> recent(int limit) {
        return runs.findRecent(limit).stream().map(this::toView).toList();
    }

    private CampaignRunView toView(CampaignRunRepository.RunRow row) {
        return new CampaignRunView(
                row.id(),
                row.campaignId(),
                row.status(),
                row.triggeredBy(),
                row.startedAt(),
                row.finishedAt(),
                json.readValue(row.outcomesJson(), new TypeReference<List<SourceOutcomeView>>() {}),
                row.error());
    }
}
