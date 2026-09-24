package dev.leadlens.organization.internal;

import dev.leadlens.collection.WebsiteCrawls;
import dev.leadlens.extraction.OrganizationCandidate;
import dev.leadlens.organization.OrganizationUpserted;
import dev.leadlens.shared.Uuids;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates or updates an organization from one sighting, with its location, contacts, aliases and provenance
 * (docs/09 §5).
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

    UUID upsert(OrganizationCandidate candidate, UUID campaignId) {
        Optional<OrganizationEntity> existing = resolver.resolve(candidate);
        OrganizationEntity organization = existing.orElseGet(() -> create(candidate));
        boolean created = existing.isEmpty();

        if (!created) {
            // OSM ranks below the Impressum, so an existing name is not overwritten; the sighting becomes an alias.
            if (!organization.getName().equalsIgnoreCase(candidate.name())) {
                details.addAlias(organization.getId(), candidate.name(), "OSM");
            }
            if (organization.getDomain() == null && candidate.domain() != null) {
                organization.setDomain(candidate.domain());
                details.recordProvenance(
                        organization.getId(),
                        "organization",
                        organization.getId(),
                        "domain",
                        candidate.rawDocumentId());
            }
        }

        UUID organizationId = organization.getId();
        candidate.aliases().forEach(alias -> details.addAlias(organizationId, alias, "OSM"));
        writeLocation(candidate, organizationId);
        writeContacts(candidate, organizationId);

        if (candidate.website() != null) {
            // The Impressum behind this URL is where the legal name, the register entry and the managing directors
            // come from (docs/08 §2). Asking on every sighting is safe: a recently crawled domain is ignored.
            websiteCrawls.enqueue(organizationId, campaignId, candidate.website());
        }

        // No personal data in the log: the company name is business data, but nothing else goes in (CLAUDE.md).
        log.debug("{} organization {} from {}", created ? "Created" : "Updated", organizationId, candidate.osmId());
        events.publishEvent(new OrganizationUpserted(organizationId, campaignId, organization.getName(), created));
        return organizationId;
    }

    private OrganizationEntity create(OrganizationCandidate candidate) {
        OrganizationEntity organization =
                new OrganizationEntity(Uuids.v7(), candidate.name(), NameNormalizer.normalize(candidate.name()));
        organization.setDomain(candidate.domain());
        organizations.saveAndFlush(organization);

        details.recordProvenance(
                organization.getId(), "organization", organization.getId(), "name", candidate.rawDocumentId());
        if (candidate.domain() != null) {
            details.recordProvenance(
                    organization.getId(), "organization", organization.getId(), "domain", candidate.rawDocumentId());
        }
        return organization;
    }

    private void writeLocation(OrganizationCandidate candidate, UUID organizationId) {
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
        details.recordProvenance(organizationId, "organization", organizationId, "location", candidate.rawDocumentId());
    }

    private void writeContacts(OrganizationCandidate candidate, UUID organizationId) {
        candidate.phones().forEach(phone -> {
            details.addContactPoint(organizationId, "PHONE", phone, true);
            details.recordProvenance(
                    organizationId, "organization", organizationId, "phone", candidate.rawDocumentId());
        });
        candidate.emails().forEach(email -> {
            // OSM only ever carries company addresses; a personal one would need the checks of docs/12
            details.addContactPoint(organizationId, "EMAIL", email, true);
            details.recordProvenance(
                    organizationId, "organization", organizationId, "email", candidate.rawDocumentId());
        });
        if (candidate.website() != null) {
            details.addContactPoint(organizationId, "WEBSITE", candidate.website(), true);
            details.recordProvenance(
                    organizationId, "organization", organizationId, "website", candidate.rawDocumentId());
        }
    }
}
