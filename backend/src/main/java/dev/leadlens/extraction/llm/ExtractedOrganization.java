package dev.leadlens.extraction.llm;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What the model is asked to read out of an Impressum (docs/09 §2). Spring AI turns this record into the JSON schema
 * it hands to Ollama, so the shape here is the contract with the model.
 *
 * <p>Nothing in here is trusted. {@code extraction.ImpressumExtractor} validates every field against the source text
 * before any of it reaches the database, and drops what it cannot confirm.
 *
 * <p>docs/09 also lists an {@code evidence} map. It is not asked of the model: a quote from the model would have to
 * be checked against the text anyway, and once we are searching the text we may as well take the quote from there.
 *
 * @param employeeRangeGuess one of 1-9, 10-49, 50-249, 250-999, 1000+, or null
 * @param isStaffingAgency Personaldienstleister are excluded from intent signals later (docs/08 §3)
 */
public record ExtractedOrganization(
        @Nullable String legalName,
        @Nullable String legalForm,
        @Nullable Address address,
        @Nullable String registerCourt,
        @Nullable String registerNumber,
        @Nullable String vatId,
        List<ExtractedPerson> managingDirectors,
        List<String> phones,
        List<String> emails,
        @Nullable String shortDescription,
        @Nullable String employeeRangeGuess,
        boolean isStaffingAgency) {

    public ExtractedOrganization {
        managingDirectors = managingDirectors == null ? List.of() : List.copyOf(managingDirectors);
        phones = phones == null ? List.of() : List.copyOf(phones);
        emails = emails == null ? List.of() : List.copyOf(emails);
    }

    public static ExtractedOrganization empty() {
        return new ExtractedOrganization(
                null, null, null, null, null, null, List.of(), List.of(), List.of(), null, null, false);
    }

    public record Address(
            @Nullable String street,
            @Nullable String postalCode,
            @Nullable String city,
            @Nullable String country) {}

    /** Name and business role only: docs/12 forbids storing anything private about a person. */
    public record ExtractedPerson(
            @Nullable String name, @Nullable String role) {}
}
