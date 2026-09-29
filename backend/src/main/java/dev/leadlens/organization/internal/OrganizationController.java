package dev.leadlens.organization.internal;

import dev.leadlens.organization.internal.OrganizationDtos.NewContact;
import dev.leadlens.organization.internal.OrganizationDtos.NewLocation;
import dev.leadlens.organization.internal.OrganizationDtos.OrganizationProfile;
import dev.leadlens.organization.internal.OrganizationDtos.PatchOrganization;
import dev.leadlens.shared.api.ResourceNotFoundException;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Organization endpoints of docs/10. No {@code @Transactional} here: that belongs on the service (CLAUDE.md). */
@RestController
@RequestMapping("/api/v1/organizations")
class OrganizationController {

    private final OrganizationProfileRepository profiles;
    private final OrganizationEditService edits;

    OrganizationController(OrganizationProfileRepository profiles, OrganizationEditService edits) {
        this.profiles = profiles;
        this.edits = edits;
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

    @PatchMapping("/{id}")
    @Operation(
            operationId = "patchOrganization",
            summary = "Corrects the fields a person can correct (S3-18).",
            description = "Only the fields that are sent change; an empty string clears a value the sources got "
                    + "wrong. Every change is recorded in the provenance trail as MANUAL, and a later crawl no "
                    + "longer overwrites it. Returns the whole profile as it now stands.")
    OrganizationProfile patch(@PathVariable UUID id, @Valid @RequestBody PatchOrganization patch) {
        return edits.patch(id, patch);
    }

    @PostMapping("/{id}/contacts")
    @Operation(
            operationId = "addOrganizationContact",
            summary = "Adds a phone number, an address or the website a source never found (S3-18).")
    OrganizationProfile addContact(@PathVariable UUID id, @Valid @RequestBody NewContact contact) {
        return edits.addContact(id, contact);
    }

    @DeleteMapping("/{id}/contacts/{contactId}")
    @Operation(operationId = "removeOrganizationContact", summary = "Removes one contact point (S3-18).")
    OrganizationProfile removeContact(@PathVariable UUID id, @PathVariable UUID contactId) {
        return edits.removeContact(id, contactId);
    }

    @PostMapping("/{id}/locations")
    @Operation(
            operationId = "addOrganizationLocation",
            summary = "Adds an address (S3-18).",
            description = "Without coordinates: the geocoding job looks them up within the quarter hour, which is "
                    + "also what puts the company on the map.")
    OrganizationProfile addLocation(@PathVariable UUID id, @Valid @RequestBody NewLocation location) {
        return edits.addLocation(id, location);
    }

    @DeleteMapping("/{id}/locations/{locationId}")
    @Operation(operationId = "removeOrganizationLocation", summary = "Removes one address (S3-18).")
    OrganizationProfile removeLocation(@PathVariable UUID id, @PathVariable UUID locationId) {
        return edits.removeLocation(id, locationId);
    }
}
