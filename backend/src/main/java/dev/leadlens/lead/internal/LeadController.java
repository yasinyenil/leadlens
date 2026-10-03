package dev.leadlens.lead.internal;

import dev.leadlens.lead.internal.LeadDtos.LeadListItem;
import dev.leadlens.shared.api.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Lead endpoints of docs/10. No {@code @Transactional} here: that belongs on the service (CLAUDE.md). */
@RestController
class LeadController {

    /** More dots than this and the browser stops being a map and starts being a progress bar. */
    private static final int MAX_MAP_POINTS = 5_000;

    private final LeadService leads;
    private final LeadStatsService stats;
    private final LeadActivityService activities;
    private final LeadExportService exports;

    LeadController(
            LeadService leads, LeadStatsService stats, LeadActivityService activities, LeadExportService exports) {
        this.leads = leads;
        this.stats = stats;
        this.activities = activities;
        this.exports = exports;
    }

    /** docs/10: the CSV export (S3-02). Same filters as the list; the suppression list applies. */
    @GetMapping(value = "/api/v1/campaigns/{campaignId}/leads.csv", produces = "text/csv")
    @Operation(
            operationId = "exportLeads",
            summary = "Exports the leads of a campaign as CSV (UTF-8 with BOM, semicolons), highest score first.",
            description = "Takes the filters of the leads list. Companies on the suppression list are left out, and "
                    + "suppressed emails, phone numbers and people are removed from their rows; the headers "
                    + "X-LeadLens-Rows and X-LeadLens-Suppressed say how many companies were exported and left out. Every exported lead gets an EXPORT "
                    + "entry in its history. At most 20,000 rows.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(
            responseCode = "200",
            content =
                    @io.swagger.v3.oas.annotations.media.Content(
                            mediaType = "text/csv",
                            schema = @io.swagger.v3.oas.annotations.media.Schema(type = "string", format = "binary")))
    ResponseEntity<byte[]> export(
            @PathVariable UUID campaignId,
            @RequestParam(required = false) @Nullable String q,
            @RequestParam(required = false) @Nullable String city,
            @RequestParam(required = false) @Nullable String status,
            @RequestParam(required = false) @Nullable Integer minScore,
            @RequestParam(required = false) @Nullable UUID similarTo,
            @RequestParam(required = false) @Nullable String category,
            @RequestParam(defaultValue = "false") boolean hasSignal,
            // last, so the generated client's positional arguments stay where they were (S3-20)
            @RequestParam(required = false) @Nullable LocalDate seenFrom,
            @RequestParam(required = false) @Nullable LocalDate seenTo,
            Principal principal) {
        LeadExportService.Export export = exports.export(
                campaignId,
                new LeadService.LeadFilter(q, city, status, minScore, similarTo, category, hasSignal, seenFrom, seenTo),
                user(principal));
        return ResponseEntity.ok()
                .header("Content-Type", "text/csv; charset=UTF-8")
                .header(
                        "Content-Disposition",
                        org.springframework.http.ContentDisposition.attachment()
                                .filename(export.fileName())
                                .build()
                                .toString())
                .header("X-LeadLens-Rows", String.valueOf(export.rows()))
                .header("X-LeadLens-Suppressed", String.valueOf(export.suppressed()))
                .body(export.content().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** docs/10: a status change (S3-01), recorded in the lead's history. */
    @PatchMapping("/api/v1/leads/{id}")
    @Operation(
            operationId = "changeLeadStatus",
            summary = "Moves a lead in the pipeline: NEW, QUALIFIED, CONTACTED, WON, LOST or DISQUALIFIED.",
            description =
                    "Writes a STATUS_CHANGE entry into the lead's history. The same status again changes nothing.")
    LeadDtos.LeadView changeStatus(
            @PathVariable UUID id, @Valid @RequestBody LeadDtos.StatusChange change, Principal principal) {
        return activities.changeStatus(id, change.status(), user(principal));
    }

    /** docs/10: notes, calls and meetings (S3-01). */
    @PostMapping("/api/v1/leads/{id}/activities")
    @Operation(operationId = "addLeadActivity", summary = "Adds a NOTE, CALL or MEETING to a lead's history.")
    ResponseEntity<LeadDtos.ActivityView> addActivity(
            @PathVariable UUID id, @Valid @RequestBody LeadDtos.NewActivity activity, Principal principal) {
        return ResponseEntity.status(201)
                .body(activities.addActivity(id, activity.type(), activity.body(), user(principal)));
    }

    @GetMapping("/api/v1/leads/{id}/activities")
    @Operation(operationId = "listLeadActivities", summary = "A lead's history, newest first.")
    List<LeadDtos.ActivityView> listActivities(@PathVariable UUID id) {
        return activities.activities(id);
    }

    @GetMapping("/api/v1/organizations/{organizationId}/leads")
    @Operation(
            operationId = "leadsOfOrganization",
            summary = "The leads of one organization, one per campaign that found it (S3-01).")
    List<LeadDtos.LeadView> ofOrganization(@PathVariable UUID organizationId) {
        return activities.ofOrganization(organizationId);
    }

    private static @Nullable String user(@Nullable Principal principal) {
        return principal == null ? null : principal.getName();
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

    /** The same numbers over every campaign, which is what the dashboard opens with (S3-16). */
    @GetMapping("/api/v1/stats")
    @Operation(
            operationId = "overallStats",
            summary = "The dashboard KPIs across every campaign.",
            description = "The same shape as the per-campaign KPIs, counted over all campaigns, so the dashboard can "
                    + "show a total before a campaign is picked.")
    LeadDtos.CampaignStats overallStats() {
        return stats.of(null);
    }

    @GetMapping("/api/v1/campaigns/{campaignId}/leads")
    @Operation(
            operationId = "listLeads",
            summary = "Lists the leads of a campaign, highest score first.",
            description =
                    "Each lead carries its score and the score's breakdown (docs/09 §7). Filters: q (full text over name and "
                            + "description, plus semantically close companies), city, status, minScore, category (a category code of "
                            + "this campaign), hasSignal (only companies with a reason to call now), similarTo (only the "
                            + "companies most similar to that organization), seenFrom and seenTo (when the lead was "
                            + "first seen, as calendar days in Europe/Berlin, both ends inclusive; the same day in both "
                            + "is one exact day and one side alone is an open-ended range). Paged by page number, "
                            + "counted from 1; the response carries the total so the UI can offer page numbers.")
    PageResponse<LeadListItem> list(
            @PathVariable UUID campaignId,
            @RequestParam(required = false) @Nullable String q,
            @RequestParam(required = false) @Nullable String city,
            @RequestParam(required = false) @Nullable String status,
            @RequestParam(required = false) @Nullable Integer minScore,
            @RequestParam(required = false) @Nullable Integer page,
            @RequestParam(required = false) @Nullable Integer limit,
            // last, so the generated client's positional arguments stay where they were
            @RequestParam(required = false) @Nullable UUID similarTo,
            @RequestParam(required = false) @Nullable String category,
            @RequestParam(defaultValue = "false") boolean hasSignal,
            // last, so the generated client's positional arguments stay where they were (S3-20)
            @RequestParam(required = false) @Nullable LocalDate seenFrom,
            @RequestParam(required = false) @Nullable LocalDate seenTo) {
        return leads.list(
                campaignId,
                new LeadService.LeadFilter(q, city, status, minScore, similarTo, category, hasSignal, seenFrom, seenTo),
                PageResponse.sanitisePage(page),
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
            @RequestParam(required = false) @Nullable UUID similarTo,
            @RequestParam(required = false) @Nullable String category,
            @RequestParam(defaultValue = "false") boolean hasSignal,
            // last, so the generated client's positional arguments stay where they were (S3-20)
            @RequestParam(required = false) @Nullable LocalDate seenFrom,
            @RequestParam(required = false) @Nullable LocalDate seenTo) {
        return leads.map(
                campaignId,
                new LeadService.LeadFilter(q, city, status, minScore, similarTo, category, hasSignal, seenFrom, seenTo),
                MAX_MAP_POINTS);
    }
}
