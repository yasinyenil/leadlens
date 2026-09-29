package dev.leadlens.organization.internal;

import dev.leadlens.organization.internal.OrganizationDtos.NewContact;
import dev.leadlens.organization.internal.OrganizationDtos.NewLocation;
import dev.leadlens.organization.internal.OrganizationDtos.OrganizationProfile;
import dev.leadlens.organization.internal.OrganizationDtos.PatchOrganization;
import dev.leadlens.shared.api.ResourceNotFoundException;
import java.util.UUID;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Corrections a person makes on the profile page (S3-18, docs/10 "Manual corrections").
 *
 * <p>The sources are often almost right: a company's website was never crawled, an Impressum gave the trading name,
 * a job posting put the warehouse in the wrong street. Every change here is recorded in the provenance trail with
 * method {@code MANUAL}, which does two things: the profile page can show who said so, and a later crawl no longer
 * overwrites what a person decided ({@link OrganizationDetailRepository#isManuallySet}).
 *
 * <p>Scores are not recomputed here. A correction takes effect on the score with the nightly rescoring of S2-07, or
 * as soon as a new signal arrives — the same path every other change takes.
 */
@Service
class OrganizationEditService {

    private static final Logger log = LoggerFactory.getLogger(OrganizationEditService.class);

    private final OrganizationRepository organizations;
    private final OrganizationDetailRepository details;
    private final OrganizationProfileRepository profiles;
    private final EmbeddingRepository embeddings;

    OrganizationEditService(
            OrganizationRepository organizations,
            OrganizationDetailRepository details,
            OrganizationProfileRepository profiles,
            EmbeddingRepository embeddings) {
        this.organizations = organizations;
        this.details = details;
        this.profiles = profiles;
        this.embeddings = embeddings;
    }

    /**
     * Applies the fields that were sent. A null field means "leave it alone"; an empty string clears the value, which
     * is how a wrong domain or a nonsense description is removed.
     */
    @Transactional
    OrganizationProfile patch(UUID id, PatchOrganization patch) {
        OrganizationEntity organization = organizations.findById(id).orElseThrow(() -> notFound(id));
        boolean textChanged = false;

        if (patch.name() != null && !patch.name().isBlank() && !patch.name().equals(organization.getName())) {
            details.addAlias(organization.getId(), organization.getName(), "MANUAL");
            organization.setName(patch.name().trim());
            prove(id, "name");
            textChanged = true;
        }
        textChanged |= set(patch.description(), organization.getDescription(), value -> {
            organization.setDescription(value);
            prove(id, "description");
        });
        set(patch.legalForm(), organization.getLegalForm(), value -> {
            organization.setLegalForm(value);
            prove(id, "legal_form");
        });
        set(patch.vatId(), organization.getVatId(), value -> {
            organization.setVatId(value);
            prove(id, "vat_id");
        });
        set(patch.domain(), organization.getDomain(), value -> {
            organization.setDomain(value);
            prove(id, "domain");
        });
        set(patch.employeeRange(), organization.getEmployeeRange(), value -> {
            organization.setEmployeeRange(value);
            prove(id, "employee_range");
        });
        // The register is one fact in two columns: a court without a number says nothing.
        if (patch.registerCourt() != null || patch.registerNumber() != null) {
            String court = blankToNull(pick(patch.registerCourt(), organization.getRegisterCourt()));
            String number = blankToNull(pick(patch.registerNumber(), organization.getRegisterNumber()));
            organization.setRegister(court, number);
            prove(id, "register_court");
            prove(id, "register_number");
        }
        if (patch.staffingAgency() != null && patch.staffingAgency() != organization.isStaffingAgency()) {
            // S2-02 said unflagging an agency is a manual correction; this is it.
            organization.setStaffingAgency(patch.staffingAgency());
            prove(id, "is_staffing_agency");
        }

        // saveAndFlush, not save: the profile is read back with plain SQL, which does not see the persistence
        // context — and a value the database refuses should fail here, not at commit time.
        organizations.saveAndFlush(organization);
        if (textChanged) {
            // The embedding is built from the name and the description, so "similar companies" must be recomputed.
            embeddings.markStale(id);
        }
        log.info("Organization {} was corrected by hand", id);
        return profile(id);
    }

    @Transactional
    OrganizationProfile addContact(UUID id, NewContact contact) {
        requireExists(id);
        boolean generic = contact.generic() == null || contact.generic();
        details.addContactPointManually(id, contact.type(), contact.value().trim(), generic);
        prove(id, fieldOf(contact.type()));
        return profile(id);
    }

    @Transactional
    OrganizationProfile removeContact(UUID id, UUID contactId) {
        requireExists(id);
        if (!details.deleteContactPoint(id, contactId)) {
            throw new ResourceNotFoundException("No contact " + contactId + " at organization " + id);
        }
        return profile(id);
    }

    @Transactional
    OrganizationProfile addLocation(UUID id, NewLocation location) {
        requireExists(id);
        if (isBlank(location.street()) && isBlank(location.postalCode()) && isBlank(location.city())) {
            throw new IllegalArgumentException("An address needs at least a street, a postal code or a city");
        }
        details.addLocationManually(
                id,
                location.kind() == null ? "UNKNOWN" : location.kind(),
                blankToNull(location.street()),
                blankToNull(location.postalCode()),
                blankToNull(location.city()),
                location.countryCode() == null ? "DE" : location.countryCode().toUpperCase(java.util.Locale.ROOT));
        prove(id, "location");
        return profile(id);
    }

    @Transactional
    OrganizationProfile removeLocation(UUID id, UUID locationId) {
        requireExists(id);
        if (!details.deleteLocation(id, locationId)) {
            throw new ResourceNotFoundException("No location " + locationId + " at organization " + id);
        }
        return profile(id);
    }

    /**
     * Applies one optional field.
     *
     * @return whether the value changed
     */
    private static boolean set(@Nullable String sent, @Nullable String current, Consumer<@Nullable String> apply) {
        if (sent == null) {
            return false;
        }
        String value = blankToNull(sent.trim());
        if (java.util.Objects.equals(value, current)) {
            return false;
        }
        apply.accept(value);
        return true;
    }

    private static @Nullable String pick(@Nullable String sent, @Nullable String current) {
        return sent == null ? current : sent;
    }

    /** The provenance field name of a contact point, e.g. {@code website} for a WEBSITE. */
    private static String fieldOf(String contactType) {
        return contactType.toLowerCase(java.util.Locale.ROOT);
    }

    private void prove(UUID id, String field) {
        details.recordProvenance(id, field, null, "MANUAL", 1.0, null);
    }

    private void requireExists(UUID id) {
        if (organizations.findById(id).isEmpty()) {
            throw notFound(id);
        }
    }

    private OrganizationProfile profile(UUID id) {
        return profiles.find(id).orElseThrow(() -> notFound(id));
    }

    private static ResourceNotFoundException notFound(UUID id) {
        return new ResourceNotFoundException("No organization " + id);
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.isBlank();
    }

    private static @Nullable String blankToNull(@Nullable String value) {
        return isBlank(value) ? null : value;
    }
}
