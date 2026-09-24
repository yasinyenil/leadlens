package dev.leadlens.extraction;

import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What one document says about an organization, before entity resolution decides whether it is a new company or
 * another sighting of a known one (docs/09).
 *
 * @param rawDocumentId the document this was read from, which becomes the provenance of every field
 * @param aliases other names seen on the same element, e.g. the OSM {@code operator}
 */
public record OrganizationCandidate(
        UUID rawDocumentId,
        String name,
        List<String> aliases,
        @Nullable String website,
        @Nullable String domain,
        List<String> phones,
        List<String> emails,
        @Nullable Address address,
        @Nullable Double latitude,
        @Nullable Double longitude,
        @Nullable String osmId) {

    public OrganizationCandidate {
        aliases = List.copyOf(aliases);
        phones = List.copyOf(phones);
        emails = List.copyOf(emails);
    }

    public boolean hasCoordinates() {
        return latitude != null && longitude != null;
    }

    /** @param countryCode ISO 3166-1 alpha-2, "DE" unless the source says otherwise */
    public record Address(
            @Nullable String street,
            @Nullable String postalCode,
            @Nullable String city,
            String countryCode) {

        public boolean isEmpty() {
            return street == null && postalCode == null && city == null;
        }
    }
}
