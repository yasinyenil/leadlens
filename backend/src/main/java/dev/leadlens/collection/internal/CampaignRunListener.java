package dev.leadlens.collection.internal;

import dev.leadlens.campaign.CampaignPlans;
import dev.leadlens.campaign.CampaignRunStarted;
import dev.leadlens.campaign.CampaignRuns;
import dev.leadlens.campaign.RegionType;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.spi.CampaignRunContext;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Runs the sources of a campaign (docs/02 data flow).
 *
 * <p>{@code @ApplicationModuleListener} ≈ a queue consumer: it runs after the {@code campaign_run} row commits, in
 * its own transaction, and the event registry keeps the event until this method returns. The HTTP request that
 * started the run is long gone by then, which is the point: an Overpass query takes minutes.
 *
 * <p>Sources run one after another, not in parallel. docs/08 allows one Overpass query at a time, and a source that
 * fails must not stop the others (docs/08 §3).
 */
@Component
class CampaignRunListener {

    private static final Logger log = LoggerFactory.getLogger(CampaignRunListener.class);

    private final CampaignPlans plans;
    private final CampaignRuns runs;
    private final CollectionService collection;

    CampaignRunListener(CampaignPlans plans, CampaignRuns runs, CollectionService collection) {
        this.plans = plans;
        this.runs = runs;
        this.collection = collection;
    }

    @ApplicationModuleListener
    void on(CampaignRunStarted event) {
        CampaignPlans.RunPlan plan = plans.find(event.campaignId()).orElse(null);
        if (plan == null) {
            runs.finish(event.runId(), List.of(), "The campaign was deleted before the run started");
            return;
        }

        CampaignRunContext.Region region = region(plan);
        if (region == null) {
            runs.finish(event.runId(), List.of(), "The campaign has no region a connector can search");
            return;
        }
        CampaignRunContext context = new CampaignRunContext(
                plan.campaignId(), region, plan.osmTags(), plan.seedTerms(), plan.negativeTerms());
        List<CampaignRuns.SourceOutcome> outcomes = new ArrayList<>();

        for (SourceType source : plan.sources()) {
            if (!collection.supports(source)) {
                // Jobsuche, Places and CSV arrive in later stories; saying so beats a silent nothing.
                log.info("No connector for {} yet, skipping it in run {}", source, event.runId());
                outcomes.add(new CampaignRuns.SourceOutcome(source, "SKIPPED", 0, 0, "No connector yet"));
                continue;
            }
            CollectionService.CollectionResult result = collection.collect(source, context, event.runId());
            outcomes.add(new CampaignRuns.SourceOutcome(
                    source, result.status().name(), result.fetched(), result.stored(), result.error()));
        }

        runs.finish(event.runId(), List.copyOf(outcomes), null);
    }

    private static CampaignRunContext.@org.jspecify.annotations.Nullable Region region(CampaignPlans.RunPlan plan) {
        if (plan.regionType() == RegionType.RADIUS
                && plan.centerLatitude() != null
                && plan.centerLongitude() != null
                && plan.radiusKm() != null) {
            return CampaignRunContext.Region.radius(plan.centerLatitude(), plan.centerLongitude(), plan.radiusKm());
        }
        return plan.regionCode() == null ? null : CampaignRunContext.Region.adminArea(plan.regionCode());
    }
}
