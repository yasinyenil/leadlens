package dev.leadlens.extraction;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What one document says about an organization, before entity resolution decides whether it is a new company or
 * another sighting of a known one (docs/09).
 *
 * <p>The same record carries an OSM element and a crawled Impressum, because both end in the same
 * {@code OrganizationService.upsert}. An OSM element simply leaves the legal fields empty. It deliberately does not
 * carry the source: naming it would make {@code extraction} depend on {@code campaign}, and the caller knows it
 * anyway (ADR-0012).
 *
 * @param rawDocumentId the document this was read from, which becomes the provenance of every field
 * @param aliases other names seen on the same element, e.g. the OSM {@code operator}
 * @param staffingAgency the company provides temporary staff (Personaldienstleister, S2-02); its job postings are not
 *     an intent signal. The quote that proves it is under {@code evidence.get("is_staffing_agency")}
 * @param siteOperator the name is the operator of a site rather than the site itself, e.g. the company behind a wind
 *     farm. One operator runs many sites that share nothing else, so entity resolution matches it by name
 *     (docs/09 §5)
 * @param evidence field name to a short quote from the source, shown in the UI behind the provenance icon
 */
public record OrganizationCandidate(
        UUID rawDocumentId,
        String name,
        List<String> aliases,
        @Nullable String legalForm,
        @Nullable String website,
        @Nullable String domain,
        List<String> phones,
        List<String> emails,
        @Nullable Address address,
        @Nullable Double latitude,
        @Nullable Double longitude,
        @Nullable String osmId,
        @Nullable String registerCourt,
        @Nullable String registerNumber,
        @Nullable String vatId,
        @Nullable String description,
        @Nullable String employeeRange,
        List<Person> people,
        boolean staffingAgency,
        boolean siteOperator,
        Map<String, String> evidence) {

    public OrganizationCandidate {
        aliases = List.copyOf(aliases);
        phones = List.copyOf(phones);
        emails = List.copyOf(emails);
        people = List.copyOf(people);
        evidence = Map.copyOf(evidence);
    }

    /** An OSM element: a place with tags, and none of the legal data that only an Impressum carries. */
    public static OrganizationCandidate fromOsm(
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
        return new OrganizationCandidate(
                rawDocumentId,
                name,
                aliases,
                null,
                website,
                domain,
                phones,
                emails,
                address,
                latitude,
                longitude,
                osmId,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                false,
                false,
                Map.of());
    }

    /**
     * The employer of a job posting (docs/08 §3): a name and the place of work, nothing more. The place is where the
     * job is, which for a warehouse posting is the warehouse, so it becomes a location of the company.
     */
    public static OrganizationCandidate fromJobPosting(
            UUID rawDocumentId,
            String employer,
            @Nullable Address workplace,
            @Nullable Double latitude,
            @Nullable Double longitude,
            @Nullable String staffingEvidence) {
        return new OrganizationCandidate(
                rawDocumentId,
                employer,
                List.of(),
                null,
                null,
                null,
                List.of(),
                List.of(),
                workplace,
                latitude,
                longitude,
                null,
                null,
                null,
                null,
                null,
                null,
                List.of(),
                staffingEvidence != null,
                false,
                staffingEvidence == null ? Map.of() : Map.of("is_staffing_agency", staffingEvidence));
    }

    /**
     * A row of a CSV list the operator imported (S2-10). Every field it carries is proved by the row; the evidence
     * names the list and the row, so the profile can say "LogiMAT 2026 exhibitors, row 12".
     */
    public static OrganizationCandidate fromCsv(
            UUID rawDocumentId,
            String name,
            @Nullable String website,
            @Nullable String domain,
            List<String> phones,
            List<String> emails,
            @Nullable Address address,
            @Nullable String description,
            Map<String, String> evidence) {
        return new OrganizationCandidate(
                rawDocumentId,
                name,
                List.of(),
                null,
                website,
                domain,
                phones,
                emails,
                address,
                null,
                null,
                null,
                null,
                null,
                null,
                description,
                null,
                List.of(),
                false,
                false,
                evidence);
    }

    /**
     * A company item from Wikidata (S3-09): curated name, website, headquarters, legal form, size and industries. The
     * item id is the evidence of every field, so the profile can link back to it.
     */
    public static OrganizationCandidate fromWikidata(
            UUID rawDocumentId,
            String name,
            @Nullable String legalForm,
            @Nullable String website,
            @Nullable String domain,
            @Nullable Address headquarters,
            @Nullable Double latitude,
            @Nullable Double longitude,
            @Nullable String description,
            @Nullable String employeeRange,
            Map<String, String> evidence) {
        return new OrganizationCandidate(
                rawDocumentId,
                name,
                List.of(),
                legalForm,
                website,
                domain,
                List.of(),
                List.of(),
                headquarters,
                latitude,
                longitude,
                null,
                null,
                null,
                null,
                description,
                employeeRange,
                List.of(),
                false,
                false,
                evidence);
    }

    /** The same sighting, marked as coming from the operator of a site (see {@code siteOperator}). */
    public OrganizationCandidate asSiteOperator() {
        return new OrganizationCandidate(
                rawDocumentId,
                name,
                aliases,
                legalForm,
                website,
                domain,
                phones,
                emails,
                address,
                latitude,
                longitude,
                osmId,
                registerCourt,
                registerNumber,
                vatId,
                description,
                employeeRange,
                people,
                staffingAgency,
                true,
                evidence);
    }

    public boolean hasCoordinates() {
        return latitude != null && longitude != null;
    }

    public boolean hasRegisterEntry() {
        return registerCourt != null && registerNumber != null;
    }

    /** @param countryCode ISO 3166-1 alpha-2, "DE" unless the source says otherwise */
    public record Address(
            @Nullable String street,
            @Nullable String postalCode,
            @Nullable String city,
            String countryCode) {

        /**
         * The country as the sources write it: an Impressum says "Deutschland", OSM sometimes "Germany", and
         * {@code location.country_code} is {@code char(2)}, so anything longer made the whole extraction fail with
         * "value too long for type character(2)" (S3-15). The column holds a code, so a name is turned into one.
         */
        private static final java.util.Map<String, String> CODE_BY_NAME = java.util.Map.ofEntries(
                java.util.Map.entry("DEUTSCHLAND", "DE"),
                java.util.Map.entry("GERMANY", "DE"),
                java.util.Map.entry("DEU", "DE"),
                java.util.Map.entry("D", "DE"),
                java.util.Map.entry("ÖSTERREICH", "AT"),
                java.util.Map.entry("OESTERREICH", "AT"),
                java.util.Map.entry("AUSTRIA", "AT"),
                java.util.Map.entry("AUT", "AT"),
                java.util.Map.entry("SCHWEIZ", "CH"),
                java.util.Map.entry("SWITZERLAND", "CH"),
                java.util.Map.entry("CHE", "CH"),
                java.util.Map.entry("NIEDERLANDE", "NL"),
                java.util.Map.entry("NETHERLANDS", "NL"),
                java.util.Map.entry("NLD", "NL"),
                java.util.Map.entry("BELGIEN", "BE"),
                java.util.Map.entry("BELGIUM", "BE"),
                java.util.Map.entry("BEL", "BE"),
                java.util.Map.entry("LUXEMBURG", "LU"),
                java.util.Map.entry("LUXEMBOURG", "LU"),
                java.util.Map.entry("LUX", "LU"),
                java.util.Map.entry("FRANKREICH", "FR"),
                java.util.Map.entry("FRANCE", "FR"),
                java.util.Map.entry("FRA", "FR"),
                java.util.Map.entry("POLEN", "PL"),
                java.util.Map.entry("POLAND", "PL"),
                java.util.Map.entry("POL", "PL"),
                java.util.Map.entry("DÄNEMARK", "DK"),
                java.util.Map.entry("DENMARK", "DK"),
                java.util.Map.entry("ITALIEN", "IT"),
                java.util.Map.entry("ITALY", "IT"),
                java.util.Map.entry("TSCHECHIEN", "CZ"),
                java.util.Map.entry("CZECHIA", "CZ"));

        public Address {
            countryCode = countryCodeOf(countryCode);
        }

        public boolean isEmpty() {
            return street == null && postalCode == null && city == null;
        }

        /** @return the two-letter code, or "DE" for anything unrecognised: every source of this product is German */
        private static String countryCodeOf(@Nullable String written) {
            String cleaned = written == null ? "" : written.trim().toUpperCase(java.util.Locale.ROOT);
            if (cleaned.length() == 2 && cleaned.chars().allMatch(Character::isLetter)) {
                return cleaned;
            }
            return CODE_BY_NAME.getOrDefault(cleaned, "DE");
        }
    }

    /**
     * A person in a business role. docs/12 allows the name, the role, the organization and the source, and nothing
     * else.
     */
    public record Person(String fullName, String role) {}
}
