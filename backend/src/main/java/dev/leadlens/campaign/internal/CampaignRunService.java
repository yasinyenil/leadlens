package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.CampaignPlans;
import dev.leadlens.campaign.CampaignRunStarted;
import dev.leadlens.campaign.CampaignRuns;
import dev.leadlens.shared.Uuids;
import dev.leadlens.shared.api.ResourceNotFoundException;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Starts and closes campaign runs (docs/10). The work itself happens in {@code collection}. */
@Service
@Transactional
class CampaignRunService implements CampaignRuns {

    private static final Logger log = LoggerFactory.getLogger(CampaignRunService.class);

    private final CampaignRunRepository runs;
    private final CampaignPlans plans;
    private final ApplicationEventPublisher events;
    private final ObjectMapper json = new ObjectMapper();

    CampaignRunService(CampaignRunRepository runs, CampaignPlans plans, ApplicationEventPublisher events) {
        this.runs = runs;
        this.plans = plans;
        this.events = events;
    }

    /**
     * @throws ResourceNotFoundException when the campaign does not exist
     * @throws IllegalStateException when it is not in a state to run, or is already running
     */
    UUID start(UUID campaignId, String triggeredBy) {
        CampaignPlans.RunPlan plan =
                plans.find(campaignId).orElseThrow(() -> new ResourceNotFoundException("No campaign " + campaignId));
        if (plan.status() != dev.leadlens.campaign.CampaignStatus.ACTIVE) {
            throw new IllegalStateException("Campaign " + plan.name() + " is " + plan.status() + ", not ACTIVE");
        }
        if (plan.sources().isEmpty()) {
            throw new IllegalStateException("Campaign " + plan.name() + " has no sources");
        }
        if (!plan.hasSomethingToSearchFor()) {
            throw new IllegalStateException(
                    "Campaign " + plan.name() + " has no approved keywords. Approve at least one OSM tag or "
                            + "search term first, otherwise the query would match everything in the region.");
        }

        UUID runId = Uuids.v7();
        try {
            runs.start(runId, campaignId, triggeredBy);
        } catch (DuplicateKeyException alreadyRunning) {
            // The unique partial index, not a read-then-write: two clicks a millisecond apart both pass a check.
            throw new IllegalStateException("Campaign " + plan.name() + " is already running");
        }
        // Delivered after this transaction commits, so collection never reads a run row that is not there yet.
        events.publishEvent(new CampaignRunStarted(runId, campaignId));
        log.info("Campaign run {} started for {} by {}", runId, campaignId, triggeredBy);
        return runId;
    }

    @Override
    public void finish(UUID runId, List<SourceOutcome> outcomes, @Nullable String error) {
        String status = statusOf(outcomes, error);
        runs.finish(runId, status, json.writeValueAsString(outcomes), error);
        log.info("Campaign run {} finished as {}", runId, status);
    }

    /** PARTIAL is the honest answer when one source failed and another delivered (docs/08 §3). */
    private static String statusOf(List<SourceOutcome> outcomes, @Nullable String error) {
        if (outcomes.isEmpty()) {
            return error == null ? "SUCCEEDED" : "FAILED";
        }
        boolean anyFailed = outcomes.stream().anyMatch(outcome -> "FAILED".equals(outcome.status()));
        boolean anySucceeded = outcomes.stream().anyMatch(outcome -> "SUCCEEDED".equals(outcome.status()));
        if (anyFailed && anySucceeded) {
            return "PARTIAL";
        }
        return anyFailed ? "FAILED" : "SUCCEEDED";
    }
}
