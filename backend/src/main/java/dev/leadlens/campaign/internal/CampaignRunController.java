package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.internal.CampaignRunDtos.CampaignRunView;
import dev.leadlens.campaign.internal.CampaignRunDtos.ExpandKeywords;
import dev.leadlens.campaign.internal.CampaignRunDtos.KeywordSuggestionsView;
import dev.leadlens.campaign.internal.CampaignRunDtos.KeywordView;
import dev.leadlens.campaign.internal.CampaignRunDtos.SaveKeywords;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Run and keyword endpoints of docs/10. No {@code @Transactional} here: that belongs on the service (CLAUDE.md). */
@RestController
class CampaignRunController {

    /** A run history longer than this belongs in the UI of S2-08, not in one response. */
    private static final int RUN_HISTORY_LIMIT = 50;

    private final CampaignRunService runs;
    private final CampaignRunQuery query;
    private final CampaignKeywordService keywords;
    private final KeywordExpansionService expansion;

    CampaignRunController(
            CampaignRunService runs,
            CampaignRunQuery query,
            CampaignKeywordService keywords,
            KeywordExpansionService expansion) {
        this.runs = runs;
        this.query = query;
        this.keywords = keywords;
        this.expansion = expansion;
    }

    @PostMapping("/api/v1/campaigns/{id}/runs")
    @Operation(
            operationId = "startCampaignRun",
            summary = "Runs a campaign now.",
            description = "Returns 202 and the run id straight away; the sources are collected in the background. "
                    + "409 when the campaign is already running, has no approved keywords, or is not ACTIVE.")
    ResponseEntity<CampaignRunView> start(@PathVariable UUID id, Principal principal) {
        UUID runId = runs.start(id, principal == null ? "unknown" : principal.getName());
        return ResponseEntity.accepted()
                .location(URI.create("/api/v1/runs/" + runId))
                .body(query.get(runId));
    }

    @GetMapping("/api/v1/campaigns/{id}/runs")
    @Operation(operationId = "listCampaignRuns", summary = "Run history of a campaign, newest first.")
    List<CampaignRunView> history(@PathVariable UUID id) {
        return query.history(id, RUN_HISTORY_LIMIT);
    }

    @GetMapping("/api/v1/runs")
    @Operation(
            operationId = "listRuns",
            summary = "The newest runs of every campaign, newest first.",
            description = "What the dashboard shows before a campaign is picked, and how the UI sees that something "
                    + "is running right now (status RUNNING).")
    List<CampaignRunView> recent(@RequestParam(required = false) @Nullable Integer limit) {
        return query.recent(limit == null ? RUN_HISTORY_LIMIT : Math.min(limit, RUN_HISTORY_LIMIT));
    }

    @GetMapping("/api/v1/runs/{runId}")
    @Operation(operationId = "getCampaignRun", summary = "One run with what each source produced.")
    CampaignRunView get(@PathVariable UUID runId) {
        return query.get(runId);
    }

    @GetMapping("/api/v1/campaigns/{id}/keywords")
    @Operation(operationId = "listCampaignKeywords", summary = "The search terms of a campaign.")
    List<KeywordView> listKeywords(@PathVariable UUID id) {
        return keywords.list(id);
    }

    @PutMapping("/api/v1/campaigns/{id}/keywords")
    @Operation(
            operationId = "saveCampaignKeywords",
            summary = "Replaces the search terms of a campaign.",
            description = "The complete list, not a patch. Only approved terms are ever sent to a source.")
    List<KeywordView> saveKeywords(@PathVariable UUID id, @Valid @RequestBody SaveKeywords request) {
        return keywords.replace(id, request.keywords());
    }

    // Not under /campaigns/{id}: the wizard asks before the campaign exists (docs/10 records the deviation).
    @PostMapping("/api/v1/campaigns/keywords:expand")
    @Operation(
            operationId = "expandKeywords",
            summary = "Suggests synonyms, OSM tags and negative terms for the given search terms.",
            description = "Asks the local LLM (docs/09 §3). OSM tags come only from osm-tag-catalog.json. Nothing is "
                    + "stored. 503 when the model is not reachable; the wizard then works without suggestions.")
    KeywordSuggestionsView expandKeywords(@Valid @RequestBody ExpandKeywords request) {
        return expansion.expand(request.seeds());
    }
}
