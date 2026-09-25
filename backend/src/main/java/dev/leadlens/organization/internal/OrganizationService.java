package dev.leadlens.organization.internal;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.WebsiteCrawls;
import dev.leadlens.extraction.OrganizationCandidate;
import dev.leadlens.organization.OrganizationUpserted;
import dev.leadlens.shared.Uuids;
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
    private final ApplicationEventPublisher events;

    OrganizationService(
            OrganizationRepository organizations,
            OrganizationDetailRepository details,
            OrganizationResolver resolver,
            WebsiteCrawls websiteCrawls,
            ApplicationEventPublisher events) {
        this.organizations = organizations;
        this.details = details;
        this.resolver = resolver;
        this.websiteCrawls = websiteCrawls;
        this.events = events;
    }

    UUID upsert(OrganizationCandidate candidate, UUID campaignId, SourceType source) {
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
        writePeople(candidate, organizationId, source);

        if (candidate.website() != null) {
            // The Impressum behind this URL is where the legal name, the register entry and the managing directors
            // come from (docs/08 §2). Asking on every sighting is safe: a recently crawled domain is ignored.
            websiteCrawls.enqueue(organizationId, campaignId, candidate.website());
        }

        // No personal data in the log: the company name is business data, but nothing else goes in (CLAUDE.md).
        log.debug("{} organization {} from {}", created ? "Created" : "Updated", organizationId, source);
        events.publishEvent(new OrganizationUpserted(organizationId, campaignId, organization.getName(), created));
        return organizationId;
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
                candidate.longitude());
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

    private void writePeople(OrganizationCandidate candidate, UUID organizationId, SourceType source) {
        candidate.people().forEach(person -> {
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
        details.recordProvenance(
                organizationId, field, candidate.rawDocumentId(), method, 1.0, evidence(candidate, field));
    }

    private static @Nullable String evidence(OrganizationCandidate candidate, String field) {
        return candidate.evidence().get(field);
    }
}
