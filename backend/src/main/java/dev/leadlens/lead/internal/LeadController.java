package dev.leadlens.lead.internal;

import dev.leadlens.lead.internal.LeadDtos.LeadListItem;
import dev.leadlens.shared.api.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Lead endpoints of docs/10. No {@code @Transactional} here: that belongs on the service (CLAUDE.md). */
@RestController
class LeadController {

    /** More dots than this and the browser stops being a map and starts being a progress bar. */
    private static final int MAX_MAP_POINTS = 5_000;

    private final LeadService leads;
    private final LeadStatsService stats;

    LeadController(LeadService leads, LeadStatsService stats) {
        this.leads = leads;
        this.stats = stats;
    }

    /** docs/10: the KPIs of the dashboard (docs/11). */
    @GetMapping("/api/v1/campaigns/{campaignId}/stats")
    @Operation(
            operationId = "campaignStats",
            summary = "The dashboard KPIs of a campaign.",
            description = "Leads total, new in 7 days, qualified (QUALIFIED or further), average score of the "
                    + "scored leads, leads per status, and new leads per day for the last 30 days (German time).")
    LeadDtos.CampaignStats stats(@PathVariable UUID campaignId) {
        return stats.of(campaignId);
    }

    @GetMapping("/api/v1/campaigns/{campaignId}/leads")
    @Operation(
            operationId = "listLeads",
            summary = "Lists the leads of a campaign, highest score first.",
            description =
                    "Each lead carries its score and the score's breakdown (docs/09 §7). Filters: q (full text over name and "
                            + "description, plus semantically close companies), city, status, minScore, similarTo (only the "
                            + "companies most similar to that organization). Cursor pagination.")
    PageResponse<LeadListItem> list(
            @PathVariable UUID campaignId,
            @RequestParam(required = false) @Nullable String q,
            @RequestParam(required = false) @Nullable String city,
            @RequestParam(required = false) @Nullable String status,
            @RequestParam(required = false) @Nullable Integer minScore,
            @RequestParam(required = false) @Nullable String cursor,
            @RequestParam(required = false) @Nullable Integer limit,
            // last, so the generated client's positional arguments stay where they were
            @RequestParam(required = false) @Nullable UUID similarTo) {
        return leads.list(
                campaignId,
                new LeadService.LeadFilter(q, city, status, minScore, similarTo),
                cursor,
                PageResponse.sanitiseLimit(limit));
    }
    /** docs/10: one point per location with coordinates, for the map view of docs/11. */
    @GetMapping("/api/v1/campaigns/{campaignId}/map")
    @Operation(
            operationId = "leadMap",
            summary = "The leads of a campaign as GeoJSON.",
            description = "Takes the same filters as the leads list. An organization with two sites appears "
                    + "twice. Capped at " + MAX_MAP_POINTS + " points; the response says when it was cut.")
    MapDtos.FeatureCollection map(
            @PathVariable UUID campaignId,
            @RequestParam(required = false) @Nullable String q,
            @RequestParam(required = false) @Nullable String city,
            @RequestParam(required = false) @Nullable String status,
            @RequestParam(required = false) @Nullable Integer minScore,
            @RequestParam(required = false) @Nullable UUID similarTo) {
        return leads.map(campaignId, new LeadService.LeadFilter(q, city, status, minScore, similarTo), MAX_MAP_POINTS);
    }
}
