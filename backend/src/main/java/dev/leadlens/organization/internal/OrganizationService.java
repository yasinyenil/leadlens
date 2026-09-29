package dev.leadlens.organization.internal;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.WebsiteCrawls;
import dev.leadlens.compliance.SuppressionKeys;
import dev.leadlens.compliance.SuppressionKind;
import dev.leadlens.compliance.Suppressions;
import dev.leadlens.extraction.JobPosting;
import dev.leadlens.extraction.OrganizationCandidate;
import dev.leadlens.organization.OrganizationUpserted;
import dev.leadlens.organization.SignalDetected;
import dev.leadlens.shared.Uuids;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates or updates an organization from one sighting, with its location, contacts, people, aliases and provenance
 * (docs/09 §5).
 *
 * <p>Both sources end here: an OSM element and a crawled Impressum are the same kind of statement about a company,
 * and only their reliability differs. That is what {@link SourcePriority} is for.
 */
@Service
@Transactional
class OrganizationService {

    private static final Logger log = LoggerFactory.getLogger(OrganizationService.class);

    private final OrganizationRepository organizations;
    private final OrganizationDetailRepository details;
    private final OrganizationResolver resolver;
    private final WebsiteCrawls websiteCrawls;
    private final SignalRepository signals;
    private final EmbeddingRepository embeddings;
    private final MergeCandidates mergeCandidates;
    private final Suppressions suppressions;
    private final ApplicationEventPublisher events;
    private final tools.jackson.databind.ObjectMapper json = new tools.jackson.databind.ObjectMapper();

    OrganizationService(
            OrganizationRepository organizations,
            OrganizationDetailRepository details,
            OrganizationResolver resolver,
            WebsiteCrawls websiteCrawls,
            SignalRepository signals,
            EmbeddingRepository embeddings,
            MergeCandidates mergeCandidates,
            Suppressions suppressions,
            ApplicationEventPublisher events) {
        this.organizations = organizations;
        this.details = details;
        this.resolver = resolver;
        this.websiteCrawls = websiteCrawls;
        this.signals = signals;
        this.embeddings = embeddings;
        this.mergeCandidates = mergeCandidates;
        this.suppressions = suppressions;
        this.events = events;
    }

    /**
     * @return empty when the suppression list keeps the company out (docs/12, S3-03): it is neither created nor updated
     */
    Optional<UUID> upsert(OrganizationCandidate sighting, UUID campaignId, SourceType source) {
        Suppressions.Matcher suppressed = suppressions.matcher();
        if (isSuppressed(sighting, suppressed)) {
            // no values in the log: which company it was is exactly what the list protects
            log.debug("A sighting from {} was dropped by the suppression list", source);
            return Optional.empty();
        }
        OrganizationCandidate candidate = withoutSuppressedValues(sighting, suppressed);
        details.lockIdentity("organization-name:" + NameNormalizer.normalize(candidate.name()));
        if (candidate.domain() != null) {
            details.lockIdentity("organization-domain:" + candidate.domain());
        }
        Optional<OrganizationEntity> existing = resolver.resolve(candidate);
        OrganizationEntity organization = existing.orElseGet(() -> create(candidate, source));
        boolean created = existing.isEmpty();
        UUID organizationId = organization.getId();

        if (!created) {
            renameIfBetterSource(organization, candidate, source);
        }
        fillMissingFields(organization, candidate, source);

        candidate.aliases().forEach(alias -> details.addAlias(organizationId, alias, source.name()));
        writeLocation(candidate, organizationId, source);
        writeContacts(candidate, organizationId, source);
        writePeople(candidate, organizationId, source, suppressed);

        if (candidate.website() != null) {
            // The Impressum behind this URL is where the legal name, the register entry and the managing directors
            // come from (docs/08 §2). Asking on every sighting is safe: a recently crawled domain is ignored.
            websiteCrawls.enqueue(organizationId, campaignId, candidate.website());
        }

        // The EmbeddingJob decides whether the text really changed; flagging every sighting is cheap (S2-04).
        embeddings.markStale(organizationId);
        // Rule 5 (S2-05): a similar name in the same city is a question for a person, not a merge.
        int proposed = mergeCandidates.proposeByNameAndCity(organizationId);
        if (proposed > 0) {
            log.debug("Organization {} might be the same as {} other(s); queued for review", organizationId, proposed);
        }
        // No personal data in the log: the company name is business data, but nothing else goes in (CLAUDE.md).
        log.debug("{} organization {} from {}", created ? "Created" : "Updated", organizationId, source);
        events.publishEvent(new OrganizationUpserted(organizationId, campaignId, organization.getName(), created));
        return Optional.of(organizationId);
    }

    /**
     * A company is kept out by its domain or its register entry. The website's host is checked too: the registrable
     * domain is only derived where the public suffix list knows the ending, and the entry must hold either way.
     */
    private static boolean isSuppressed(OrganizationCandidate candidate, Suppressions.Matcher suppressed) {
        if (candidate.domain() != null && suppressed.isSuppressed(SuppressionKind.DOMAIN, candidate.domain())) {
            return true;
        }
        if (candidate.website() != null && suppressed.isSuppressed(SuppressionKind.DOMAIN, candidate.website())) {
            return true;
        }
        return candidate.hasRegisterEntry()
                && suppressed.isSuppressed(
                        SuppressionKind.ORG_REGISTER,
                        SuppressionKeys.register(candidate.registerCourt(), candidate.registerNumber()));
    }

    /** Suppressed phone numbers and emails are dropped before anything is stored. */
    private static OrganizationCandidate withoutSuppressedValues(
            OrganizationCandidate c, Suppressions.Matcher suppressed) {
        List<String> phones = c.phones().stream()
                .filter(phone -> !suppressed.isSuppressed(SuppressionKind.PHONE, phone))
                .toList();
        List<String> emails = c.emails().stream()
                .filter(email -> !suppressed.isSuppressed(SuppressionKind.EMAIL, email))
                .toList();
        if (phones.size() == c.phones().size() && emails.size() == c.emails().size()) {
            return c;
        }
        return new OrganizationCandidate(
                c.rawDocumentId(),
                c.name(),
                c.aliases(),
                c.legalForm(),
                c.website(),
                c.domain(),
                phones,
                emails,
                c.address(),
                c.latitude(),
                c.longitude(),
                c.osmId(),
                c.registerCourt(),
                c.registerNumber(),
                c.vatId(),
                c.description(),
                c.employeeRange(),
                c.people(),
                c.staffingAgency(),
                c.siteOperator(),
                c.evidence());
    }

    /**
     * A job posting (docs/08 §3): the employer becomes or updates an organization, and the posting becomes a
     * JOB_POSTING signal on it. The signal is announced once; a re-run that sees the same refnr refreshes it quietly.
     *
     * <p>A staffing agency is recorded like any employer, but its postings are not a signal (S2-02, docs/08 §3): an
     * agency hiring warehouse staff is filling a client's warehouse, not its own. The posting stays in
     * {@code raw_document}, so nothing is lost if the flag turns out wrong and is taken back.
     */
    Optional<UUID> recordJobPosting(JobPosting posting, UUID campaignId) {
        Optional<UUID> upserted = upsert(posting.employer(), campaignId, SourceType.JOBSUCHE);
        if (upserted.isEmpty()) {
            return upserted;
        }
        UUID organizationId = upserted.get();
        if (organizations
                .findById(organizationId)
                .map(OrganizationEntity::isStaffingAgency)
                .orElse(false)) {
            log.debug("Posting {} is from a staffing agency; no signal", posting.refnr());
            return upserted;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("refnr", posting.refnr());
        if (posting.occupation() != null) {
            payload.put("occupation", posting.occupation());
        }
        OrganizationCandidate.Address workplace = posting.employer().address();
        if (workplace != null && workplace.city() != null) {
            payload.put("city", workplace.city());
        }
        signals.upsert(
                        organizationId,
                        "JOB_POSTING",
                        posting.title(),
                        posting.url(),
                        posting.publishedAt(),
                        json.writeValueAsString(payload),
                        posting.refnr())
                .map(signalId -> {
                    embeddings.markStale(organizationId); // the job titles are part of the embedded text
                    return signalId;
                })
                .ifPresent(signalId -> events.publishEvent(new SignalDetected(
                        signalId, organizationId, campaignId, "JOB_POSTING", posting.publishedAt())));
        return upserted;
    }

    private OrganizationEntity create(OrganizationCandidate candidate, SourceType source) {
        OrganizationEntity fresh =
                new OrganizationEntity(Uuids.v7(), candidate.name(), NameNormalizer.normalize(candidate.name()));
        fresh.setDomain(candidate.domain());
        // The returned instance is the managed one. Ids are assigned by us, so Spring Data treats the entity as
        // existing and merges it, and merge returns a copy: writing to the original afterwards would change
        // nothing at all.
        OrganizationEntity organization = organizations.saveAndFlush(fresh);
        prove(organization.getId(), candidate, source, "name");
        if (candidate.domain() != null) {
            prove(organization.getId(), candidate, source, "domain");
        }
        return organization;
    }

    /**
     * docs/09 §5: a better source may overwrite the name. In practice this is the Impressum replacing the sign at
     * the gate that OSM recorded, and the OSM name becomes an alias rather than disappearing.
     */
    private void renameIfBetterSource(
            OrganizationEntity organization, OrganizationCandidate candidate, SourceType source) {
        if (organization.getName().equalsIgnoreCase(candidate.name())) {
            return;
        }
        if (details.isManuallySet(organization.getId(), "name")) {
            // A person decided this name (S3-18); a crawl adds its own as an alias instead of arguing.
            details.addAlias(organization.getId(), candidate.name(), source.name());
            return;
        }
        SourceType current = details.sourceOf(organization.getId(), "name").orElse(null);
        if (SourcePriority.outranks(source, current)) {
            details.addAlias(organization.getId(), organization.getName(), current == null ? "" : current.name());
            organization.setName(candidate.name());
            prove(organization.getId(), candidate, source, "name");
        } else {
            details.addAlias(organization.getId(), candidate.name(), source.name());
        }
    }

    /**
     * Everything else is filled only when it is still empty. Overwriting a legal field needs the full conflict
     * resolution and the merge history of S2-05; filling a gap needs neither and can never lose data.
     */
    private void fillMissingFields(
            OrganizationEntity organization, OrganizationCandidate candidate, SourceType source) {
        UUID id = organization.getId();
        if (organization.getDomain() == null && candidate.domain() != null) {
            organization.setDomain(candidate.domain());
            prove(id, candidate, source, "domain");
        }
        if (organization.getLegalForm() == null && candidate.legalForm() != null) {
            organization.setLegalForm(candidate.legalForm());
            prove(id, candidate, source, "legal_form");
        }
        if (organization.getRegisterNumber() == null && candidate.hasRegisterEntry()) {
            organization.setRegister(candidate.registerCourt(), candidate.registerNumber());
            prove(id, candidate, source, "register_number");
            prove(id, candidate, source, "register_court");
        }
        if (organization.getVatId() == null && candidate.vatId() != null) {
            organization.setVatId(candidate.vatId());
            prove(id, candidate, source, "vat_id");
        }
        if (organization.getDescription() == null && candidate.description() != null) {
            organization.setDescription(candidate.description());
            prove(id, candidate, source, "description");
        }
        if (organization.getEmployeeRange() == null && candidate.employeeRange() != null) {
            organization.setEmployeeRange(candidate.employeeRange());
            prove(id, candidate, source, "employee_range");
        }
        // S2-02: once an agency, always an agency. A later posting without the wording does not make it one of the
        // companies it supplies; unflagging is a manual correction.
        if (!organization.isStaffingAgency() && candidate.staffingAgency()) {
            organization.markAsStaffingAgency();
            prove(id, candidate, source, "is_staffing_agency");
            log.debug("Organization {} flagged as a staffing agency from {}", id, source);
        }
    }

    private void writeLocation(OrganizationCandidate candidate, UUID organizationId, SourceType source) {
        OrganizationCandidate.Address address = candidate.address();
        if (address == null && !candidate.hasCoordinates()) {
            return;
        }
        details.upsertLocation(
                organizationId,
                candidate.osmId(),
                address == null ? null : address.street(),
                address == null ? null : address.postalCode(),
                address == null ? null : address.city(),
                address == null ? "DE" : address.countryCode(),
                candidate.latitude(),
                candidate.longitude(),
                source.name()); // who placed the point: OSM, or the workplace coordinates of a JOBSUCHE posting
        prove(organizationId, candidate, source, "location");
    }

    private void writeContacts(OrganizationCandidate candidate, UUID organizationId, SourceType source) {
        candidate.phones().forEach(phone -> {
            details.addContactPoint(organizationId, "PHONE", phone, true);
            prove(organizationId, candidate, source, "phone");
        });
        candidate.emails().forEach(email -> {
            // Only company addresses reach this point; a personal one would need the checks of docs/12
            details.addContactPoint(organizationId, "EMAIL", email, true);
            prove(organizationId, candidate, source, "email");
        });
        if (candidate.website() != null) {
            details.addContactPoint(organizationId, "WEBSITE", candidate.website(), true);
            prove(organizationId, candidate, source, "website");
        }
    }

    /** A person on the suppression list is not stored at this company (docs/12). */
    private void writePeople(
            OrganizationCandidate candidate, UUID organizationId, SourceType source, Suppressions.Matcher suppressed) {
        candidate.people().stream()
                .filter(person -> !suppressed.isSuppressed(
                        SuppressionKind.PERSON_NAME_ORG, SuppressionKeys.person(person.fullName(), organizationId)))
                .forEach(person -> {
                    details.upsertPerson(organizationId, person.fullName(), person.role());
                    prove(organizationId, candidate, source, "person:" + person.fullName());
                });
    }

    /**
     * Records where a field came from. The method is RULE or LLM for a crawled page and SOURCE_FIELD for a
     * structured source such as OSM, where the value was a field to begin with and nothing was interpreted.
     */
    private void prove(UUID organizationId, OrganizationCandidate candidate, SourceType source, String field) {
        String method = source == SourceType.WEBSITE ? "LLM" : "SOURCE_FIELD";
        if (field.equals("is_staffing_agency") && source != SourceType.WEBSITE) {
            method = "RULE"; // read from wording in a structured record, not a field the source provides
        }
        details.recordProvenance(
                organizationId, field, candidate.rawDocumentId(), method, 1.0, evidence(candidate, field));
    }

    private static @Nullable String evidence(OrganizationCandidate candidate, String field) {
        return candidate.evidence().get(field);
    }
}
