package dev.leadlens.extraction.internal;

import dev.leadlens.extraction.llm.ExtractedOrganization;
import dev.leadlens.extraction.llm.ExtractedOrganization.Address;
import dev.leadlens.extraction.llm.ExtractedOrganization.ExtractedPerson;
import dev.leadlens.extraction.rules.ExtractedFacts;
import dev.leadlens.extraction.rules.PostalCodes;
import dev.leadlens.extraction.rules.RuleExtractor;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The hallucination guard of docs/09 §2, done in Java because a model cannot be asked to mark its own inventions.
 *
 * <p>The principle is simple: a field is kept only if it can be found in the source text, or if a deterministic rule
 * already found the same thing. Everything else is dropped and recorded, so a model that starts making things up
 * shows up in {@code llm_call.validation_errors} instead of in the database.
 */
@Component
public class ExtractionValidator {

    /** docs/07 constrains {@code organization.employee_range} to exactly these. */
    private static final Set<String> EMPLOYEE_RANGES = Set.of("1-9", "10-49", "50-249", "250-999", "1000+");

    private static final int MAX_DESCRIPTION_LENGTH = 300;

    private final PostalCodes postalCodes;

    public ExtractionValidator(PostalCodes postalCodes) {
        this.postalCodes = postalCodes;
    }

    /**
     * @param sourceText the text the model was given
     * @param rules what the deterministic extractors found in the same text
     */
    public Validated validate(ExtractedOrganization model, String sourceText, ExtractedFacts rules) {
        List<String> errors = new ArrayList<>();
        String haystack = normalise(sourceText);

        String legalName = keepIfInText(model.legalName(), haystack, "legalName", errors);
        String legalForm = model.legalForm() == null ? rules.legalForm() : model.legalForm();

        String registerNumber = validRegisterNumber(model.registerNumber(), haystack, errors);
        String registerCourt = keepIfInText(model.registerCourt(), haystack, "registerCourt", errors);
        if (rules.register() != null) {
            // The rule read both halves out of the same text, so it outranks the model (ADR-0010).
            registerCourt = rules.register().court();
            registerNumber = rules.register().number();
        } else if (registerNumber == null || registerCourt == null) {
            registerNumber = null;
            registerCourt = null; // an HRB number without its court identifies nothing (docs/09 §5)
        }

        String vatId = rules.vatId() != null ? rules.vatId() : validVatId(model.vatId(), haystack, errors);
        Address address = validAddress(model.address(), rules, errors);
        List<ExtractedPerson> people = validPeople(model, rules, haystack, errors);

        String employeeRange = model.employeeRangeGuess();
        if (employeeRange != null && !EMPLOYEE_RANGES.contains(employeeRange)) {
            errors.add("employeeRangeGuess=" + employeeRange + " is not one of " + EMPLOYEE_RANGES);
            employeeRange = null;
        }

        String description = model.shortDescription();
        if (description != null && description.length() > MAX_DESCRIPTION_LENGTH) {
            description = description.substring(0, MAX_DESCRIPTION_LENGTH).trim();
            errors.add("shortDescription was longer than " + MAX_DESCRIPTION_LENGTH + " characters");
        }

        // Phones and emails come from the rules alone. libphonenumber and the email rule already read the whole
        // page, so the model can add nothing here except mistakes.
        if (hasExtraContacts(model, rules)) {
            errors.add("model returned phone or email values the rules did not find; ignored");
        }

        ExtractedOrganization accepted = new ExtractedOrganization(
                legalName,
                legalForm,
                address,
                registerCourt,
                registerNumber,
                vatId,
                people,
                rules.phones(),
                rules.emails(),
                description,
                employeeRange,
                model.isStaffingAgency());
        return new Validated(accepted, List.copyOf(errors));
    }

    /**
     * The rules read the labelled lines of the Impressum and are already proven against the text, so they are the
     * starting point; the model may only add people it can also point at. That order matters: with the fake profile,
     * and whenever the model returns nothing, the directors still land in the database.
     */
    private List<ExtractedPerson> validPeople(
            ExtractedOrganization model, ExtractedFacts rules, String haystack, List<String> errors) {
        List<ExtractedPerson> people = new ArrayList<>(rules.managingDirectors().stream()
                .map(person -> new ExtractedPerson(person.fullName(), person.role()))
                .toList());
        for (ExtractedPerson person : model.managingDirectors()) {
            if (person.name() == null || person.name().isBlank()) {
                continue;
            }
            if (!contains(haystack, person.name())) {
                // A person who is not on the page is personal data about someone uninvolved (docs/12).
                errors.add("managingDirector is not in the text");
                continue;
            }
            String name = person.name().trim();
            if (people.stream().noneMatch(known -> known.name().equalsIgnoreCase(name))) {
                people.add(new ExtractedPerson(name, role(person.role())));
            }
        }
        return List.copyOf(people);
    }

    private @Nullable Address validAddress(@Nullable Address model, ExtractedFacts rules, List<String> errors) {
        ExtractedFacts.PostalAddress rule = rules.address();
        if (rule != null) {
            return new Address(rule.street(), rule.postalCode(), rule.city(), "DE");
        }
        if (model == null) {
            return null;
        }
        if (model.postalCode() != null && !postalCodes.isKnown(model.postalCode())) {
            errors.add("postalCode=" + model.postalCode() + " does not exist");
            return null;
        }
        return model;
    }

    private @Nullable String validRegisterNumber(@Nullable String value, String haystack, List<String> errors) {
        if (value == null) {
            return null;
        }
        Optional<String> normalised = RuleExtractor.normaliseRegisterNumber(value);
        if (normalised.isEmpty()) {
            errors.add("registerNumber=" + value + " is not a register number");
            return null;
        }
        String compact = normalised.get().replace(" ", "").toLowerCase(Locale.ROOT);
        if (!haystack.replace(" ", "").contains(compact)) {
            errors.add("registerNumber=" + value + " is not in the text");
            return null;
        }
        return normalised.get();
    }

    private @Nullable String validVatId(@Nullable String value, String haystack, List<String> errors) {
        if (value == null) {
            return null;
        }
        String compact = value.replace(" ", "").toUpperCase(Locale.ROOT);
        if (!RuleExtractor.isValidVatId(compact)) {
            errors.add("vatId=" + value + " fails the checksum");
            return null;
        }
        if (!haystack.replace(" ", "").contains(compact.toLowerCase(Locale.ROOT))) {
            errors.add("vatId=" + value + " is not in the text");
            return null;
        }
        return compact;
    }

    private static boolean hasExtraContacts(ExtractedOrganization model, ExtractedFacts rules) {
        boolean extraEmail =
                model.emails().stream().anyMatch(email -> !rules.emails().contains(email.toLowerCase(Locale.ROOT)));
        return extraEmail || model.phones().size() > rules.phones().size();
    }

    private static @Nullable String keepIfInText(
            @Nullable String value, String haystack, String field, List<String> errors) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (contains(haystack, value)) {
            return value.trim();
        }
        errors.add(field + " is not in the text");
        return null;
    }

    private static boolean contains(String haystack, String needle) {
        return haystack.contains(normalise(needle));
    }

    /** Lower case, one space between words: the model tidies whitespace, and that must not count as an invention. */
    private static String normalise(String text) {
        return text.toLowerCase(Locale.GERMAN).replaceAll("\\s+", " ").trim();
    }

    private static String role(@Nullable String role) {
        return role == null || role.isBlank() ? "Geschäftsführer" : role.trim();
    }

    /** @param accepted the model output with every unconfirmed field removed */
    public record Validated(ExtractedOrganization accepted, List<String> errors) {}
}
