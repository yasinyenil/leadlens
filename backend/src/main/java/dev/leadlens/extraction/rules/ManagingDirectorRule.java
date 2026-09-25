package dev.leadlens.extraction.rules;

import dev.leadlens.extraction.rules.ExtractedFacts.ManagingDirector;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The people a German Impressum has to name (docs/09 §1). The LLM confirms them later; the rule finds the obvious
 * cases, which is most of them.
 *
 * <p>docs/12 allows the name and the business role, and nothing else. The rule therefore extracts exactly those two
 * and is deliberately strict about what counts as a name: a false positive here means personal data about a person
 * who has nothing to do with the company.
 */
final class ManagingDirectorRule {

    private static final Pattern LABEL = Pattern.compile(
            "^\\s*(Gesch(?:ä|ae)ftsf(?:ü|ue)hrer(?:in)?(?:nen)?|Gesch(?:ä|ae)ftsf(?:ü|ue)hrung|"
                    + "Vertreten\\s+durch|Vertretungsberechtigt(?:e|er)?|Vorstandsvorsitzende(?:r)?|Vorstand|"
                    + "Inhaber(?:in)?)\\s*(?:\\([^)]*\\))?\\s*[:.\\-–]?\\s*(.*)$",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern SEPARATOR = Pattern.compile("\\s*(?:,|;|/|\\bund\\b|&)\\s*");

    /** Name particles that are lower case and still part of a name. */
    private static final List<String> PARTICLES = List.of("von", "van", "de", "der", "den", "zu", "zur", "am", "del");

    /** Titles we keep, because they are printed as part of the name on the page. */
    private static final Pattern TITLE =
            Pattern.compile("^(Dr|Prof|Dipl|Ing|Mag|MBA|LL)\\.?", Pattern.CASE_INSENSITIVE);

    private static final int MAX_CONTINUATION_LINES = 3;

    private ManagingDirectorRule() {}

    static List<ManagingDirector> findIn(String text) {
        List<String> lines = text.lines().map(String::trim).toList();
        LinkedHashSet<ManagingDirector> found = new LinkedHashSet<>();

        for (int i = 0; i < lines.size(); i++) {
            Matcher matcher = LABEL.matcher(lines.get(i));
            if (!matcher.matches()) {
                continue;
            }
            String role = role(matcher.group(1));
            String remainder = matcher.group(2).trim();
            if (remainder.isEmpty()) {
                // "Geschäftsführer:" on its own line with the names below it is a very common Impressum layout
                remainder = String.join(", ", continuation(lines, i));
            }
            names(remainder).forEach(name -> found.add(new ManagingDirector(name, role)));
        }
        return List.copyOf(found);
    }

    private static List<String> continuation(List<String> lines, int labelLine) {
        List<String> names = new ArrayList<>();
        for (int i = labelLine + 1; i < lines.size() && names.size() < MAX_CONTINUATION_LINES; i++) {
            String line = lines.get(i);
            if (line.isEmpty() || LABEL.matcher(line).matches() || !looksLikeName(line)) {
                break;
            }
            names.add(line);
        }
        return names;
    }

    private static String role(String label) {
        String lower = label.toLowerCase(Locale.GERMAN);
        if (lower.startsWith("vorstand")) {
            return "Vorstand";
        }
        if (lower.startsWith("inhaber")) {
            return "Inhaber";
        }
        return "Geschäftsführer";
    }

    private static List<String> names(String remainder) {
        return SEPARATOR
                .splitAsStream(remainder)
                .map(String::trim)
                .filter(ManagingDirectorRule::looksLikeName)
                .toList();
    }

    /**
     * Two or more words, each starting upper case or a known particle, no digits, no email. Strict on purpose: it is
     * better to leave a director to the LLM than to record a stray line as a person.
     */
    private static boolean looksLikeName(String candidate) {
        if (candidate.isBlank() || candidate.length() > 60 || candidate.matches(".*[0-9@].*")) {
            return false;
        }
        String[] words = candidate.split("\\s+");
        if (words.length < 2 || words.length > 5) {
            return false;
        }
        int capitalised = 0;
        for (String word : words) {
            String bare = TITLE.matcher(word).replaceFirst("");
            if (bare.isEmpty()) {
                continue; // a pure title such as "Dr."
            }
            if (Character.isUpperCase(bare.charAt(0))) {
                capitalised++;
            } else if (!PARTICLES.contains(bare.toLowerCase(Locale.GERMAN))) {
                return false;
            }
        }
        return capitalised >= 2;
    }
}
