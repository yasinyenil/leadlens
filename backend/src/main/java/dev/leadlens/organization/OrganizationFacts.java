package dev.leadlens.organization;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The facts about an organization that {@code scoring} turns into a score (docs/09 §7). Read-only; the score is
 * computed elsewhere, so this module never needs to know how points are handed out.
 */
public interface OrganizationFacts {

    /**
     * @param campaignId the campaign whose categories count for the category fit
     * @return empty when the organization does not exist; a merged id answers for its survivor
     */
    Optional<Facts> of(UUID organizationId, UUID campaignId);

    /**
     * @param classification CLASSIFIED, UNCLASSIFIED, MANUAL, or null when it was never classified for this campaign
     * @param topCategory the best of the campaign's categories, null when there is none
     * @param jobPostings every JOB_POSTING signal, newest first; the model decides which are recent enough
     * @param newLocations every NEW_LOCATION signal, newest first
     * @param reachable a phone number or a contact form is known
     */
    record Facts(
            UUID organizationId,
            @Nullable String classification,
            @Nullable Category topCategory,
            @Nullable String employeeRange,
            boolean staffingAgency,
            List<Site> sites,
            List<Instant> jobPostings,
            List<Instant> newLocations,
            boolean reachable) {

        public Facts {
            sites = List.copyOf(sites);
            jobPostings = List.copyOf(jobPostings);
            newLocations = List.copyOf(newLocations);
        }
    }

    record Category(UUID categoryId, String label, double confidence) {}

    record Site(double latitude, double longitude) {}
}
