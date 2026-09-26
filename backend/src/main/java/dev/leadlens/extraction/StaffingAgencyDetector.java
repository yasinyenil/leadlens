package dev.leadlens.extraction;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Recognises temporary staffing agencies (Personaldienstleister, Zeitarbeit) by their wording (docs/08 §3, S2-02).
 *
 * <p>An agency hiring warehouse staff for a client says nothing about the agency's own demand, so its postings must
 * not count as an intent signal. German agencies are unusually easy to recognise: the licence they need is called
 * "Arbeitnehmerüberlassung", and they say so in names, job titles and the Impressum.
 *
 * <p>Whole words only, so "Lagerzeitarbeiter" is not a hit on "Zeitarbeit" by accident and "Hayssen" is not Hays. A
 * pure function of its input, like the rest of {@code extraction} (ADR-0012).
 */
@Component
public class StaffingAgencyDetector {

    /** Wording an agency uses about itself or its postings. */
    private static final List<Pattern> TERMS = List.of(
            word("personal-?dienstleist\\p{L}*"), // Personaldienstleister, Personal-Dienstleistungen
            word("zeitarbeit\\p{L}*"), // Zeitarbeit, Zeitarbeitsfirma, Zeitarbeitsunternehmen
            word("arbeitnehmer-?(?:ü|ue)berlassung\\p{L}*"),
            word("personalvermittlung\\p{L}*"),
            word("personal-?leasing"),
            word("personal[- ]?service\\p{L}*"), // Personalservice, Personal-Service GmbH
            word("leiharbeit\\p{L}*"),
            word("staffing"),
            word("temporary staff\\p{L}*"),
            word("zeitpersonal"));

    /** "keine Zeitarbeit", "ohne Arbeitnehmerüberlassung", "no temporary staffing", right before the hit. */
    private static final Pattern NEGATION = Pattern.compile(
            "(?<![\\p{L}])(?:keine?|kein\\p{L}*|ohne|nicht|no|not|non)(?:\\s+\\p{L}+)?[\\s-]*$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** The large agencies whose names do not say what they do. */
    private static final List<Pattern> BRANDS = List.of(
            word("randstad"),
            word("adecco"),
            word("manpower(?:group)?"),
            word("tempton"),
            word("orizon"),
            word("persona service"),
            word("trenkwalder"),
            word("amadeus fire"),
            word("gi group"),
            word("timepartner"),
            word("hays"),
            word("dis ag"),
            word("allbecon"),
            word("piening"),
            word("i\\.\\s?k\\.\\s?hofmann"));

    /**
     * @param texts employer name, job title, page text, ... — nulls are skipped
     * @return the first hit as it appears in the text, which becomes the evidence for the flag
     */
    public Optional<String> match(@Nullable String... texts) {
        for (String text : texts) {
            if (text == null || text.isBlank()) {
                continue;
            }
            for (Pattern pattern : TERMS) {
                Optional<String> hit = firstAffirmed(pattern, text);
                if (hit.isPresent()) {
                    return hit;
                }
            }
            for (Pattern pattern : BRANDS) {
                Optional<String> hit = firstAffirmed(pattern, text);
                if (hit.isPresent()) {
                    return hit;
                }
            }
        }
        return Optional.empty();
    }

    /**
     * The line of the text the hit stands on, shortened, for the provenance icon in the UI. Empty when there is no
     * hit, which is also how the LLM's claim is checked (docs/09 §2: nothing believed without the text).
     */
    public Optional<String> quote(@Nullable String text) {
        if (text == null) {
            return Optional.empty();
        }
        for (String line : text.split("\\R")) {
            if (match(line).isPresent()) {
                String trimmed = line.trim();
                return Optional.of(
                        trimmed.length() <= 160
                                ? trimmed
                                : trimmed.substring(0, 160).trim() + "...");
            }
        }
        return Optional.empty();
    }

    /**
     * The first hit that is not denied. Employers advertise against agencies ("Staplerfahrer – keine Zeitarbeit",
     * "Direktanstellung ohne Arbeitnehmerüberlassung"), and reading that as a confession would silence exactly the
     * companies that hire for themselves.
     */
    private static Optional<String> firstAffirmed(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            String before = text.substring(Math.max(0, matcher.start() - 30), matcher.start());
            if (!NEGATION.matcher(before).find()) {
                return Optional.of(matcher.group().trim());
            }
        }
        return Optional.empty();
    }

    /** Case-insensitive whole word; letters on either side (including umlauts) end the match. */
    private static Pattern word(String regex) {
        return Pattern.compile(
                "(?<![\\p{L}\\p{N}])" + regex + "(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }
}
