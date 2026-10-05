package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.internal.CampaignDtos.CampaignView;
import dev.leadlens.campaign.internal.CampaignDtos.CreateCampaign;
import dev.leadlens.campaign.internal.CampaignDtos.PatchCampaign;
import dev.leadlens.campaign.internal.CampaignDtos.RegionView;
import dev.leadlens.shared.api.PageResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Campaign endpoints of docs/10. No {@code @Transactional} here: that belongs on the service (CLAUDE.md). */
@RestController
@RequestMapping("/api/v1/campaigns")
class CampaignController {

    private final CampaignService campaigns;

    CampaignController(CampaignService campaigns) {
        this.campaigns = campaigns;
    }

    @GetMapping
    @Operation(
            summary = "Lists campaigns, newest last. Paged by page number, counted from 1; archived ones are "
                    + "hidden by default. With type (repeatable), only the campaigns that have every given type.")
    PageResponse<CampaignView> list(
            @RequestParam(required = false) @Nullable Integer page,
            @RequestParam(required = false) @Nullable Integer limit,
            @RequestParam(defaultValue = "false") boolean includeArchived,
            @RequestParam(required = false) @Nullable List<String> type) {
        return campaigns.list(page, limit, includeArchived, type == null ? List.of() : type);
    }

    @PostMapping
    @Operation(summary = "Creates a campaign and resolves its region polygon.")
    ResponseEntity<CampaignView> create(@Valid @RequestBody CreateCampaign request) {
        CampaignView created = campaigns.create(request);
        return ResponseEntity.created(URI.create("/api/v1/campaigns/" + created.id()))
                .body(created);
    }

    @GetMapping("/{id}")
    CampaignView get(@PathVariable UUID id) {
        return campaigns.get(id);
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Updates the given fields only; null means unchanged.")
    CampaignView patch(@PathVariable UUID id, @Valid @RequestBody PatchCampaign request) {
        return campaigns.patch(id, request);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Archives the campaign. Its leads and provenance stay.")
    ResponseEntity<Void> archive(@PathVariable UUID id) {
        campaigns.archive(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/types")
    @Operation(summary = "The names of every campaign type in use, in alphabetical order (S3-24).")
    List<String> types() {
        return campaigns.availableTypes();
    }

    @GetMapping("/regions")
    @Operation(summary = "The 16 Bundesländer a campaign can use as an ADMIN_AREA region.")
    List<RegionView> regions() {
        return campaigns.availableRegions();
    }
}
