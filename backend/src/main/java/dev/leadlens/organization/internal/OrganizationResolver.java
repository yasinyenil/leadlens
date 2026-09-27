package dev.leadlens.organization.internal;

import dev.leadlens.extraction.OrganizationCandidate;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Entity resolution, rules 1 to 4 of docs/09 §5: the first rule that hits wins, and a hit means "this sighting is that
 * organization". Rule 5 (a near miss) never merges on its own; {@link MergeCandidates} puts it in the review queue.
 *
 * <p>Rule 4 came early with S2-01: a job posting carries neither a register entry nor a domain, so without it every
 * posting of the same employer at the same warehouse would be a new company.
 */
@Component
class OrganizationResolver {

    static final double RULE_3_MIN_NAME_SIMILARITY = 0.5;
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

        return byRegister
                .or(() -> byDomain)
                .or(() -> byPhone(candidate))
                .or(() -> byNameNearby(candidate))
                .or(() -> bySiteOperatorName(candidate));
    }

    /**
     * Rule 4b: the operator of a site (a wind farm, a solar park) is matched by its exact normalised name, but only
     * when exactly one organization carries it. One operator runs parks that share no domain, no register entry
     * and no location, so without this every park would become a company of its own. Requiring a single match
     * keeps two different firms that happen to share a name apart: they go to the review queue instead.
     */
    private Optional<OrganizationEntity> bySiteOperatorName(OrganizationCandidate candidate) {
        if (!candidate.siteOperator()) {
            return Optional.empty();
        }
        List<OrganizationEntity> sameName =
                organizations.findByNameNormalizedAndMergedIntoIsNull(NameNormalizer.normalize(candidate.name()));
        return sameName.size() == 1 ? Optional.of(sameName.getFirst()) : Optional.empty();
    }

    /** Rule 3: the same number, excluding service hotlines, which many unrelated companies share with a provider. */
    private Optional<OrganizationEntity> byPhone(OrganizationCandidate candidate) {
        List<String> phones =
                candidate.phones().stream().filter(phone -> !isHotline(phone)).toList();
        if (phones.isEmpty()) {
            return Optional.empty();
        }
        return organizations.findByPhoneAndSimilarName(
                phones, NameNormalizer.normalize(candidate.name()), RULE_3_MIN_NAME_SIMILARITY);
    }

    /**
     * German service numbers (0800 free, 0180x shared cost, 0900 premium, 0137/0138 mass calls) are rented from
     * providers and routed to call centres; the same one can front dozens of companies.
     */
    static boolean isHotline(String e164) {
        return e164.startsWith("+49800")
                || e164.startsWith("+49180")
                || e164.startsWith("+49900")
                || e164.startsWith("+49137")
                || e164.startsWith("+49138");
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
