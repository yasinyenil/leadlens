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

    private final LeadService leads;

    LeadController(LeadService leads) {
        this.leads = leads;
    }

    @GetMapping("/api/v1/campaigns/{campaignId}/leads")
    @Operation(
            operationId = "listLeads",
            summary = "Lists the leads of a campaign, highest score first.",
            description = "Scores are 0 until the scoring of S2-06 exists. Filters: q (full text over name and "
                    + "description), city, status, minScore. Cursor pagination.")
    PageResponse<LeadListItem> list(
            @PathVariable UUID campaignId,
            @RequestParam(required = false) @Nullable String q,
            @RequestParam(required = false) @Nullable String city,
            @RequestParam(required = false) @Nullable String status,
            @RequestParam(required = false) @Nullable Integer minScore,
            @RequestParam(required = false) @Nullable String cursor,
            @RequestParam(required = false) @Nullable Integer limit) {
        return leads.list(
                campaignId,
                new LeadService.LeadFilter(q, city, status, minScore),
                cursor,
                PageResponse.sanitiseLimit(limit));
    }
}
