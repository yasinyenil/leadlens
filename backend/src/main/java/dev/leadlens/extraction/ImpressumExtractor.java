package dev.leadlens.extraction;

import com.google.common.net.InternetDomainName;
import dev.leadlens.extraction.internal.ExtractionValidator;
import dev.leadlens.extraction.llm.ExtractedOrganization;
import dev.leadlens.extraction.llm.LlmCall;
import dev.leadlens.extraction.llm.LlmException;
import dev.leadlens.extraction.llm.LlmGateway;
import dev.leadlens.extraction.rules.ExtractedFacts;
import dev.leadlens.extraction.rules.RuleExtractor;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Reads a crawled page into an {@link OrganizationCandidate} (docs/09): rules first, the model second, and nothing
 * believed without checking it against the text.
 *
 * <p>Stays a pure function of its arguments so {@code extraction} remains a leaf module (ADR-0012): it is handed the
 * text and hands back a candidate, and never touches a repository.
 */
@Component
public class ImpressumExtractor {

    private static final Logger log = LoggerFactory.getLogger(ImpressumExtractor.class);

    /** docs/09 §2: the model sees at most this much text, Impressum section first. */
    private static final int MAX_PROMPT_CHARACTERS = 6_000;

    /** Below this there is nothing for a model to read, and the rules are cheaper anyway. */
    private static final int MIN_TEXT_FOR_LLM = 120;

    private static final String PROMPT_VERSION = "extract-org@v1";

    private static final Pattern LEGAL_NOTICE_URL =
            Pattern.compile("impressum|imprint|legal-?notice", Pattern.CASE_INSENSITIVE);

    /** Wording that only appears where a company states who it legally is. */
    private static final List<String> LEGAL_NOTICE_MARKERS = List.of(
            "impressum",
            "angaben gemäß § 5",
            "vertreten durch",
            "registergericht",
            "handelsregister",
            "umsatzsteuer-identifikationsnummer",
            "ust-idnr");

    private final RuleExtractor rules;
    private final LlmGateway llm;
    private final ExtractionValidator validator;
    private final PromptLibrary prompts;
    private final StaffingAgencyDetector staffing;

    public ImpressumExtractor(
            RuleExtractor rules,
            LlmGateway llm,
            ExtractionValidator validator,
            PromptLibrary prompts,
            StaffingAgencyDetector staffing) {
        this.rules = rules;
        this.llm = llm;
        this.validator = validator;
        this.prompts = prompts;
        this.staffing = staffing;
    }

    /**
     * Whether this page is worth an LLM call at all. A careers page costs the same as an Impressum and says nothing
     * about who the company legally is.
     */
    public static boolean isLegalNotice(@Nullable String url, @Nullable String cleanText) {
        if (url != null && LEGAL_NOTICE_URL.matcher(url).find()) {
            return true;
        }
        if (cleanText == null) {
            return false;
        }
        String lower = cleanText.toLowerCase(Locale.GERMAN);
        return LEGAL_NOTICE_MARKERS.stream().anyMatch(lower::contains);
    }

    /**
     * @param url the page the text came from, used for the website and the domain
     * @return empty when not even a name could be established, in which case there is nothing to store
     */
    public Optional<ExtractionResult> extract(UUID rawDocumentId, @Nullable String url, @Nullable String cleanText) {
        if (cleanText == null || cleanText.isBlank()) {
            return Optional.empty();
        }
        ExtractedFacts facts = rules.extract(cleanText);

        boolean usedLlm = false;
        ExtractedOrganization model = ExtractedOrganization.empty();
        LlmCall call = new LlmCall("extract-org", PROMPT_VERSION, null, prompt(cleanText, facts), rawDocumentId);
        if (cleanText.length() >= MIN_TEXT_FOR_LLM) {
            try {
                model = llm.structured(call, ExtractedOrganization.class);
                usedLlm = true;
            } catch (LlmException unreachable) {
                // The rules already found most of an Impressum; losing the model degrades the result, not the run.
                log.warn("Falling back to rules only for document {}: {}", rawDocumentId, unreachable.getMessage());
            }
        }

        ExtractionValidator.Validated validated = validator.validate(model, cleanText, facts);
        List<String> errors = new ArrayList<>(validated.errors());
        // S2-02: "this is a staffing agency" silences every job posting of the company, so a small model's hunch is
        // not enough. An agency needs the licence for Arbeitnehmerüberlassung and says so; no such line, no flag.
        Optional<String> staffingQuote = staffing.quote(cleanText);
        if (model.isStaffingAgency() && staffingQuote.isEmpty()) {
            errors.add("isStaffingAgency: the text names no staffing business");
        }
        if (usedLlm) {
            // docs/09 §2: what the guard threw away belongs in llm_call.validation_errors, where a model that
            // starts drifting becomes visible.
            llm.recordValidationErrors(call, errors);
        }
        ExtractedOrganization accepted = validated.accepted();

        Optional<String> name = name(accepted, cleanText);
        if (name.isEmpty()) {
            return Optional.empty();
        }
        // The name alone is enough ("… Personaldienstleistungen GmbH"); the model's claim needs its line in the text.
        Optional<String> staffingEvidence = staffing.match(name.get())
                .map(hit -> name.get())
                .or(() -> accepted.isStaffingAgency() ? staffingQuote : Optional.empty());
        OrganizationCandidate candidate =
                candidate(rawDocumentId, url, cleanText, name.get(), accepted, staffingEvidence.orElse(null));
        return Optional.of(new ExtractionResult(candidate, usedLlm, List.copyOf(errors)));
    }

    // --- prompt ------------------------------------------------------------------

    private String prompt(String cleanText, ExtractedFacts facts) {
        return prompts.render(PROMPT_VERSION, Map.of("hints", hints(facts), "text", truncate(cleanText)));
    }

    private static String hints(ExtractedFacts facts) {
        List<String> hints = new ArrayList<>();
        if (facts.legalForm() != null) {
            hints.add("legal form: " + facts.legalForm());
        }
        if (facts.register() != null) {
            hints.add("register: " + facts.register().court() + " "
                    + facts.register().number());
        }
        if (facts.vatId() != null) {
            hints.add("VAT id: " + facts.vatId());
        }
        if (facts.address() != null) {
            hints.add("address: " + describe(facts.address()));
        }
        facts.managingDirectors().forEach(person -> hints.add("person: " + person.fullName() + ", " + person.role()));
        return hints.isEmpty() ? "(none)" : String.join("\n", hints);
    }

    private static String describe(ExtractedFacts.PostalAddress address) {
        return String.join(
                        " ",
                        address.street() == null ? "" : address.street(),
                        address.postalCode(),
                        address.city() == null ? "" : address.city())
                .trim();
    }

    /** docs/09 §2: the Impressum section comes first, so a truncation never cuts the part that matters. */
    static String truncate(String text) {
        if (text.length() <= MAX_PROMPT_CHARACTERS) {
            return text;
        }
        int start = text.toLowerCase(Locale.GERMAN).indexOf("impressum");
        int from = start < 0 ? 0 : start;
        return text.substring(from, Math.min(text.length(), from + MAX_PROMPT_CHARACTERS));
    }

    // --- candidate ---------------------------------------------------------------

    /**
     * Without a model, or with a name it could not prove, the first line carrying the legal form is the company
     * name. On a German Impressum that line is almost always the company itself.
     */
    private static Optional<String> name(ExtractedOrganization accepted, String cleanText) {
        if (accepted.legalName() != null) {
            return Optional.of(accepted.legalName());
        }
        if (accepted.legalForm() == null) {
            return Optional.empty();
        }
        return cleanText
                .lines()
                .map(String::trim)
                .filter(line -> line.length() > 2 && line.length() < 120)
                .filter(line -> line.contains(accepted.legalForm()))
                .findFirst();
    }

    /** @param staffingEvidence the quote that makes this a staffing agency, or null when it is not one */
    private static OrganizationCandidate candidate(
            UUID rawDocumentId,
            @Nullable String url,
            String cleanText,
            String name,
            ExtractedOrganization accepted,
            @Nullable String staffingEvidence) {
        Map<String, String> evidence = evidence(cleanText, name, accepted);
        if (staffingEvidence != null) {
            evidence.put("is_staffing_agency", staffingEvidence);
        }
        ExtractedOrganization.Address address = accepted.address();
        return new OrganizationCandidate(
                rawDocumentId,
                name,
                List.of(),
                accepted.legalForm(),
                siteRoot(url),
                domain(url),
                accepted.phones(),
                accepted.emails(),
                address == null ? null : toAddress(address),
                null,
                null,
                null,
                accepted.registerCourt(),
                accepted.registerNumber(),
                accepted.vatId(),
                accepted.shortDescription(),
                accepted.employeeRangeGuess(),
                accepted.managingDirectors().stream()
                        .map(person -> new OrganizationCandidate.Person(person.name(), person.role()))
                        .toList(),
                staffingEvidence != null,
                false,
                evidence);
    }

    private static OrganizationCandidate.Address toAddress(ExtractedOrganization.Address address) {
        return new OrganizationCandidate.Address(
                address.street(),
                address.postalCode(),
                address.city(),
                address.country() == null ? "DE" : address.country());
    }

    /** One short quote per field, so the profile page can say where a value came from (docs/11). */
    private static Map<String, String> evidence(String cleanText, String name, ExtractedOrganization accepted) {
        Map<String, String> evidence = new LinkedHashMap<>();
        put(evidence, cleanText, "name", name);
        put(evidence, cleanText, "legal_form", accepted.legalForm());
        put(evidence, cleanText, "register_number", accepted.registerNumber());
        put(evidence, cleanText, "register_court", accepted.registerCourt());
        put(evidence, cleanText, "vat_id", accepted.vatId());
        if (accepted.address() != null) {
            put(evidence, cleanText, "location", accepted.address().postalCode());
        }
        accepted.managingDirectors()
                .forEach(person -> put(evidence, cleanText, "person:" + person.name(), person.name()));
        return evidence;
    }

    private static void put(Map<String, String> evidence, String cleanText, String field, @Nullable String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        quote(cleanText, value).ifPresent(line -> evidence.put(field, line));
    }

    /** The line the value stands on, shortened. The quote is taken from the text, never from the model. */
    private static Optional<String> quote(String cleanText, String value) {
        String needle = value.toLowerCase(Locale.GERMAN);
        return cleanText
                .lines()
                .filter(line -> line.toLowerCase(Locale.GERMAN).contains(needle))
                .findFirst()
                .map(line -> line.length() <= 160
                        ? line.trim()
                        : line.substring(0, 160).trim() + "...");
    }

    private static @Nullable String siteRoot(@Nullable String url) {
        try {
            URI uri = URI.create(url);
            return uri.getHost() == null ? null : uri.getScheme() + "://" + uri.getHost();
        } catch (RuntimeException notAUrl) {
            return null;
        }
    }

    private static @Nullable String domain(@Nullable String url) {
        try {
            InternetDomainName host =
                    InternetDomainName.from(URI.create(url).getHost().toLowerCase(Locale.ROOT));
            return host.isUnderPublicSuffix() ? host.topPrivateDomain().toString() : null;
        } catch (RuntimeException notADomain) {
            return null;
        }
    }
}
