package dev.leadlens.organization.internal;

import dev.leadlens.extraction.OrganizationCandidate;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Entity resolution, rules 1, 2 and 4 of docs/09 §5. The first rule that hits wins; rules 3 (phone) and 5 (the review
 * queue for near misses) arrive with S2-05.
 *
 * <p>Rule 4 came early with S2-01: a job posting carries neither a register entry nor a domain, so without it every
 * posting of the same employer at the same warehouse would be a new company.
 */
@Component
class OrganizationResolver {

    static final double RULE_4_MIN_NAME_SIMILARITY = 0.85;
    static final double RULE_4_MAX_METERS = 200;

    private final OrganizationRepository organizations;

    OrganizationResolver(OrganizationRepository organizations) {
        this.organizations = organizations;
    }

    Optional<OrganizationEntity> resolve(OrganizationCandidate candidate) {
        // Rule 1: same commercial register entry. The strongest identity a German company has, and since S1-08 the
        // crawled Impressum actually provides it.
        Optional<OrganizationEntity> byRegister = candidate.hasRegisterEntry()
                ? organizations.findByRegisterCourtAndRegisterNumberAndMergedIntoIsNull(
                        candidate.registerCourt(), candidate.registerNumber())
                : Optional.empty();

        // Rule 2: same registrable domain. Free-mail and site builders were already filtered out upstream.
        Optional<OrganizationEntity> byDomain = candidate.domain() == null
                ? Optional.empty()
                : organizations.findByDomainAndMergedIntoIsNull(candidate.domain());

        return byRegister.or(() -> byDomain).or(() -> byNameNearby(candidate));
    }

    /** Rule 4: name similarity ≥ 0.85 and a known location within 200 m. Needs coordinates, so OSM and Jobsuche. */
    private Optional<OrganizationEntity> byNameNearby(OrganizationCandidate candidate) {
        if (!candidate.hasCoordinates()) {
            return Optional.empty();
        }
        return organizations.findSimilarNameNearby(
                NameNormalizer.normalize(candidate.name()),
                candidate.domain(),
                candidate.latitude(),
                candidate.longitude(),
                RULE_4_MIN_NAME_SIMILARITY,
                RULE_4_MAX_METERS);
    }
}
