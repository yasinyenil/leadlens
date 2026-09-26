package dev.leadlens.campaign.internal;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Request and response records of the taxonomy endpoints (docs/10). */
final class TaxonomyDtos {

    private TaxonomyDtos() {}

    /**
     * One category of a campaign.
     *
     * @param code UPPER_SNAKE_CASE; anything else is turned into it on save
     * @param description what the classifier reads, so it should say what is in and what is out
     */
    @Schema(name = "TaxonomyCategory")
    record CategoryView(
            @NotBlank @Size(max = 40) String code,
            @NotBlank @Size(max = 80) String label,
            @NotBlank @Size(max = 500) String description) {}

    /** PUT body: the complete taxonomy, as the wizard shows it. */
    @Schema(name = "SaveTaxonomy")
    record SaveTaxonomy(@NotNull List<@Valid CategoryView> categories) {}

    /** What the model gets to propose categories from; asked before the campaign exists, like keyword expansion. */
    @Schema(name = "ProposeTaxonomy")
    record ProposeTaxonomy(
            @NotBlank String name,
            @Nullable String description,
            @NotEmpty List<String> seeds) {}
}
