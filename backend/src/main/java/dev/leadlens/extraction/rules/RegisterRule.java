package dev.leadlens.extraction.rules;

import dev.leadlens.extraction.rules.ExtractedFacts.Register;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The commercial register entry (docs/09 §1): "HRB 12345" plus the court that keeps it. Together they are the
 * strongest identity a German company has, and rule 1 of the entity resolution in docs/09 §5.
 */
final class RegisterRule {

    /**
     * HRB/HRA (companies), GnR (cooperatives), PR (partnerships), VR (associations), with the court suffix that
     * some registers add ("HRB 145677 B").
     *
     * <p>Horizontal whitespace only, and the suffix may not be followed by a letter or a hyphen. Both restrictions
     * exist for the same reason: on an Impressum the next line is usually "USt-IdNr.", and a plain whitespace class
     * with a word-boundary suffix reads that as "HRB 12345 USt".
     */
    private static final Pattern NUMBER = Pattern.compile(
            "\\b(HRB|HRA|GnR|PR|VR)[ \\t]*\\.?[ \\t]*(\\d{1,7})(?:[ \\t]*([A-Z]{1,3})(?![\\w-]))?",
            Pattern.CASE_INSENSITIVE);

    /**
     * Only horizontal whitespace between the words: on an Impressum the court is on one line and the register
     * number on the next, and a plain {@code \s} would happily read "Amtsgericht Krefeld Registernummer".
     */
    private static final Pattern COURT = Pattern.compile(
            "(?:Registergericht|Amtsgericht|Handelsregister[ \\t]+(?:des|beim|bei[ \\t]+dem)[ \\t]+Amtsgerichts?)"
                    + "[ \\t]*[:.]?[ \\t]*(?:Amtsgericht[ \\t]+)?"
                    + "([A-ZÄÖÜ][A-Za-zÄÖÜäöüß.-]+"
                    + "(?:[ \\t]+(?:a\\.|am|an|der|im|d\\.)?[ \\t]*[A-ZÄÖÜ][A-Za-zÄÖÜäöüß.-]+){0,2})",
            Pattern.CASE_INSENSITIVE);

    /** Written without a comma, "Amtsgericht Krefeld HRB 12345" would otherwise end up as a two-word town. */
    private static final List<String> REGISTER_KINDS = List.of("HRB", "HRA", "GNR", "PR", "VR");

    private RegisterRule() {}

    static Optional<Register> findIn(String text) {
        Optional<String> number = number(text);
        Optional<String> court = court(text);
        // Half an entry is worse than none: entity resolution rule 1 needs both, and a lone number is ambiguous
        // because HRB numbers restart at every court.
        return number.isPresent() && court.isPresent()
                ? Optional.of(new Register(court.get(), number.get()))
                : Optional.empty();
    }

    static Optional<String> number(String text) {
        Matcher matcher = NUMBER.matcher(text);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String kind = matcher.group(1).toUpperCase(Locale.ROOT);
        if (kind.equals("GNR")) {
            kind = "GnR";
        }
        String suffix = matcher.group(3) == null ? "" : " " + matcher.group(3);
        return Optional.of(kind + " " + matcher.group(2) + suffix);
    }

    static Optional<String> court(String text) {
        Matcher matcher = COURT.matcher(text);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String place = trimRegisterKind(matcher.group(1).trim());
        if (place.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(place.regionMatches(true, 0, "Amtsgericht", 0, 11) ? place : "Amtsgericht " + place);
    }

    private static String trimRegisterKind(String place) {
        int lastSpace = place.lastIndexOf(' ');
        if (lastSpace < 0) {
            return place;
        }
        String lastWord = place.substring(lastSpace + 1).toUpperCase(Locale.ROOT);
        return REGISTER_KINDS.contains(lastWord) ? place.substring(0, lastSpace).trim() : place;
    }
}
