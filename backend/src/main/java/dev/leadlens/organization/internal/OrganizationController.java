package dev.leadlens.organization.internal;

import dev.leadlens.organization.internal.OrganizationDtos.OrganizationProfile;
import dev.leadlens.shared.api.ResourceNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Organization endpoints of docs/10. No {@code @Transactional} here: that belongs on the service (CLAUDE.md). */
@RestController
@RequestMapping("/api/v1/organizations")
class OrganizationController {

    private final OrganizationProfileRepository profiles;

    OrganizationController(OrganizationProfileRepository profiles) {
        this.profiles = profiles;
    }

    @GetMapping("/{id}")
    @Operation(
            operationId = "getOrganization",
            summary = "The full profile of one organization.",
            description = "Includes locations, contacts, people, aliases and the provenance of every field, which "
                    + "is what the source icons of the UI show.")
    OrganizationProfile get(@PathVariable UUID id) {
        return profiles.find(id).orElseThrow(() -> new ResourceNotFoundException("No organization " + id));
    }
}
