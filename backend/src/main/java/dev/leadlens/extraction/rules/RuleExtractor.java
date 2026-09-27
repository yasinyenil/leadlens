package dev.leadlens.extraction.rules;

import org.springframework.stereotype.Component;

/**
 * Runs every rule of docs/09 §1 over one text.
 *
 * <p>"Rules first, LLM second" (ADR-0010): with 4 GB of VRAM the model is the bottleneck, so anything a regular
 * expression can prove is never asked of it. What the rules find here also goes into the prompt as a hint, and
 * serves as the hallucination guard for what comes back.
 */
@Component
public class RuleExtractor {

    private final PostalCodes postalCodes;

    public RuleExtractor(PostalCodes postalCodes) {
        this.postalCodes = postalCodes;
    }

    /**
     * @param text the readable text of a page ({@code raw_document.clean_text}), not HTML
     */
    public ExtractedFacts extract(String text) {
        if (text == null || text.isBlank()) {
            return ExtractedFacts.empty();
        }
        // Emails are read from the de-obfuscated text, everything else from the original: turning "info at
        // firma.de" into an address must not change what the address rule sees a line above it.
        return new ExtractedFacts(
                PhoneRule.findIn(text),
                EmailRule.findIn(text),
                RegisterRule.findIn(text).orElse(null),
                VatIdRule.findIn(text).orElse(null),
                AddressRule.findIn(text, postalCodes).orElse(null),
                LegalFormRule.findIn(text).orElse(null),
                ManagingDirectorRule.findIn(text));
    }

    /**
     * Whether a VAT identification number is real, not just nine digits. Exposed because the hallucination guard of
     * docs/09 §2 runs the same check over what the model returns.
     */
    /** The legal form a name carries, e.g. "GmbH & Co. KG" for "Windpark Hohe Heide GmbH & Co. KG". */
    public static java.util.Optional<String> legalFormOf(String name) {
        return name == null ? java.util.Optional.empty() : LegalFormRule.findIn(name);
    }

    public static boolean isValidVatId(String vatId) {
        return vatId != null && VatIdRule.hasValidChecksum(vatId);
    }

    /** Normalises a register number the model returned, e.g. "hrb12345" to "HRB 12345"; empty when it is not one. */
    public static java.util.Optional<String> normaliseRegisterNumber(String registerNumber) {
        return registerNumber == null ? java.util.Optional.empty() : RegisterRule.number(registerNumber);
    }
}
