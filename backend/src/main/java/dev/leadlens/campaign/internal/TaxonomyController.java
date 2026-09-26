package dev.leadlens.campaign.internal;

import dev.leadlens.campaign.internal.TaxonomyDtos.CategoryView;
import dev.leadlens.campaign.internal.TaxonomyDtos.ProposeTaxonomy;
import dev.leadlens.campaign.internal.TaxonomyDtos.SaveTaxonomy;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Taxonomy endpoints of docs/10. */
@RestController
class TaxonomyController {

    private final TaxonomyService taxonomy;

    TaxonomyController(TaxonomyService taxonomy) {
        this.taxonomy = taxonomy;
    }

    // Not under /campaigns/{id}: the wizard asks before the campaign exists (docs/10 records the deviation).
    @PostMapping("/api/v1/campaigns/taxonomy:propose")
    @Operation(operationId = "proposeTaxonomy", summary = "Suggests 5 to 10 categories from the local LLM.")
    List<CategoryView> propose(@Valid @RequestBody ProposeTaxonomy request) {
        return taxonomy.propose(request);
    }

    @GetMapping("/api/v1/campaigns/{id}/taxonomy")
    @Operation(operationId = "getTaxonomy", summary = "The categories of a campaign.")
    List<CategoryView> get(@PathVariable UUID id) {
        return taxonomy.list(id);
    }

    @PutMapping("/api/v1/campaigns/{id}/taxonomy")
    @Operation(operationId = "saveTaxonomy", summary = "Replaces the categories of a campaign.")
    List<CategoryView> save(@PathVariable UUID id, @Valid @RequestBody SaveTaxonomy request) {
        return taxonomy.replace(id, request.categories());
    }
}
