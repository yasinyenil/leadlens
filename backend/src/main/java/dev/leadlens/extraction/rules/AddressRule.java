package dev.leadlens.extraction.rules;

import dev.leadlens.extraction.rules.ExtractedFacts.PostalAddress;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * The postal address (docs/09 §1): a "PLZ Stadt" line, with the street line that belongs to it.
 *
 * <p>Works on lines, which is why {@code CleanText} keeps the line structure: on a German Impressum the street and
 * the "PLZ Stadt" line are what identifies the place, and running them together would make both unrecognisable.
 */
final class AddressRule {

    /** Closes a street pattern: digits, an optional letter, optionally a range such as 12-14, end of line. */
    private static final String HOUSE_NUMBER =
            "[ \\t]+\\d{1,4}[ ]?[a-zA-Z]?(?:[ ]?[-/][ ]?\\d{1,4}[ ]?[a-zA-Z]?)?)[ \\t]*,?[ \\t]*$";

    private static final Pattern POSTAL_CODE_AND_CITY = Pattern.compile(
            "(?<!\\d)(\\d{5})\\s+([A-ZÄÖÜ][A-Za-zÄÖÜäöüß.-]+(?:[ /-][A-ZÄÖÜa-zäöü][A-Za-zÄÖÜäöüß.-]*){0,3})");

    /** The confident case: a word ending in one of the usual German street suffixes, then a house number. */
    private static final Pattern STREET_WITH_SUFFIX = Pattern.compile(
            "^([A-ZÄÖÜ][A-Za-zÄÖÜäöüß.-]*(?:[ -][A-Za-zÄÖÜäöüß.-]+)*"
                    + "(?:stra(?:ß|ss)e|str\\.|str|weg|allee|platz|gasse|ring|damm|ufer|chaussee|hof|markt|hafen|"
                    + "berg|feld|park|zeile|steig|pfad|bogen|winkel|kamp|heide|wall|tor|br(?:ü|ue)cke|anger)"
                    + "\\.?" + HOUSE_NUMBER,
            Pattern.CASE_INSENSITIVE);

    /**
     * The fallback: any short capitalised phrase followed by a house number. Plenty of German streets end in
     * nothing recognisable ("Am Rheinhafen 3a", "Zur Alten Ziegelei 7"), so the suffix list alone loses addresses.
     */
    private static final Pattern STREET_PLAIN =
            Pattern.compile("^([A-ZÄÖÜ][A-Za-zÄÖÜäöüß.-]*(?:[ -][A-Za-zÄÖÜäöüß.-]+){0,3}" + HOUSE_NUMBER);

    /** Lines that end in a number but are never a street. */
    private static final Pattern NOT_A_STREET = Pattern.compile(
            "^(?:Postfach|Tel|Telefon|Fon|Fax|Mobil|Handy|USt|HRB|HRA|GnR|VR|PR|Sitz|Seite|Stand|Version|"
                    + "Nr|Nummer|Zimmer|Raum|Artikelnummer)\\b",
            Pattern.CASE_INSENSITIVE);

    /** How many lines above the "PLZ Stadt" line the street may be. */
    private static final int STREET_LOOKBACK = 3;

    private AddressRule() {}

    static Optional<PostalAddress> findIn(String text, PostalCodes postalCodes) {
        // Commas are line breaks for our purposes: "Hafenstraße 14, 47809 Krefeld" is one line but two facts.
        List<String> lines = text.lines()
                .flatMap(line -> java.util.Arrays.stream(line.split(",")))
                .map(String::trim)
                .toList();

        for (int i = 0; i < lines.size(); i++) {
            Matcher matcher = POSTAL_CODE_AND_CITY.matcher(lines.get(i));
            if (!matcher.find()) {
                continue;
            }
            String postalCode = matcher.group(1);
            if (!postalCodes.isKnown(postalCode)) {
                continue; // five digits that are not a postal code: a price, a year range, an article number
            }
            return Optional.of(new PostalAddress(
                    street(lines, i),
                    postalCode,
                    cleanCity(matcher.group(2)),
                    postalCodes.stateOf(postalCode).orElse(null)));
        }
        return Optional.empty();
    }

    /** Looks upwards from the "PLZ Stadt" line, trying the confident pattern on every line before the loose one. */
    private static @Nullable String street(List<String> lines, int postalCodeLine) {
        int from = Math.max(0, postalCodeLine - STREET_LOOKBACK);
        for (Pattern pattern : List.of(STREET_WITH_SUFFIX, STREET_PLAIN)) {
            for (int i = postalCodeLine; i >= from; i--) {
                String line = lines.get(i).trim();
                if (NOT_A_STREET.matcher(line).find()) {
                    continue;
                }
                Matcher matcher = pattern.matcher(line);
                if (matcher.matches()) {
                    return matcher.group(1).trim();
                }
            }
        }
        return null;
    }

    /** Drops what follows the city on the same line, e.g. "Krefeld Deutschland". */
    private static String cleanCity(String city) {
        String cleaned = city.trim();
        for (String suffix : List.of(" Deutschland", " Germany")) {
            if (cleaned.toLowerCase(Locale.GERMAN).endsWith(suffix.toLowerCase(Locale.GERMAN))) {
                cleaned =
                        cleaned.substring(0, cleaned.length() - suffix.length()).trim();
            }
        }
        return cleaned;
    }
}
