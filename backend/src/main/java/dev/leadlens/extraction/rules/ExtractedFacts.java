package dev.leadlens.extraction.rules;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * What the rules could prove about an organization from one text. Every field is optional: rules never guess, and a
 * field the rules cannot find is left for the LLM (ADR-0010).
 */
public record ExtractedFacts(
        List<String> phones,
        List<String> emails,
        @Nullable Register register,
        @Nullable String vatId,
        @Nullable PostalAddress address,
        @Nullable String legalForm,
        List<ManagingDirector> managingDirectors) {

    public ExtractedFacts {
        phones = List.copyOf(phones);
        emails = List.copyOf(emails);
        managingDirectors = List.copyOf(managingDirectors);
    }

    public static ExtractedFacts empty() {
        return new ExtractedFacts(List.of(), List.of(), null, null, null, null, List.of());
    }

    /** The commercial register entry, which is rule 1 of the entity resolution in docs/09 §5. */
    public record Register(String court, String number) {}

    /**
     * @param state the Bundesland, filled in from {@code plz-de.csv} when the postal code is known
     */
    public record PostalAddress(
            @Nullable String street,
            String postalCode,
            @Nullable String city,
            @Nullable String state) {}

    /**
     * A person in a business role. docs/12 allows exactly this much: name, role, organization and source — never
     * anything private.
     */
    public record ManagingDirector(String fullName, String role) {}
}
