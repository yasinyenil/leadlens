package dev.leadlens.organization.internal;

import dev.leadlens.extraction.OrganizationCandidate;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Entity resolution, rules 1 and 2 of docs/09 §5. The first rule that hits wins; rules 3 to 5 (phone, geo distance,
 * fuzzy name) arrive with S2-05, which also brings the review queue.
 */
@Component
class OrganizationResolver {

    private final OrganizationRepository organizations;

    OrganizationResolver(OrganizationRepository organizations) {
        this.organizations = organizations;
    }

    Optional<OrganizationEntity> resolve(OrganizationCandidate candidate) {
        // Rule 1: same commercial register entry. OSM rarely knows it, websites do (S1-06).
        Optional<OrganizationEntity> byRegister = Optional.empty();

        // Rule 2: same registrable domain. Free-mail and site builders were already filtered out by the mapper.
        Optional<OrganizationEntity> byDomain = candidate.domain() == null
                ? Optional.empty()
                : organizations.findByDomainAndMergedIntoIsNull(candidate.domain());

        return byRegister.or(() -> byDomain);
    }
}
