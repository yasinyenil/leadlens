package dev.leadlens.organization.internal;

import dev.leadlens.organization.internal.OrganizationDtos.SimilarView;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * "Similar companies" of docs/11 (S2-04). A separate call rather than part of the profile, so the profile never waits
 * for a vector search and still loads for an organization that has not been embedded yet.
 */
@RestController
class SimilarOrganizationsController {

    private final EmbeddingRepository embeddings;

    SimilarOrganizationsController(EmbeddingRepository embeddings) {
        this.embeddings = embeddings;
    }

    @GetMapping("/api/v1/organizations/{id}/similar")
    @Operation(
            operationId = "similarOrganizations",
            summary = "The organizations most similar to this one, best first.",
            description = "Empty until the organization has been embedded, which the EmbeddingJob does every few "
                    + "minutes.")
    List<SimilarView> similar(@PathVariable UUID id, @RequestParam(defaultValue = "10") int limit) {
        return embeddings.similarTo(id, Math.max(1, Math.min(limit, 50))).stream()
                .map(n -> new SimilarView(n.organizationId(), n.name(), n.city(), (float) n.similarity()))
                .toList();
    }
}
