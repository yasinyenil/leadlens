package dev.leadlens.extraction.rules;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The legal form (docs/09 §1). A dictionary, not a guess: the list of German legal forms is closed, and inventing
 * one would poison the name normalisation that the entity resolution depends on.
 */
final class LegalFormRule {

    /** Canonical spelling to the pattern that finds it. Order matters only for readability; see {@link #findIn}. */
    private static final Map<String, Pattern> FORMS = new LinkedHashMap<>();

    static {
        put("GmbH & Co. KG", "GmbH\\s*&\\s*Co\\.?\\s*KG");
        put("AG & Co. KG", "AG\\s*&\\s*Co\\.?\\s*KG");
        put("GmbH & Co. KGaA", "GmbH\\s*&\\s*Co\\.?\\s*KGaA");
        put("UG (haftungsbeschränkt)", "UG\\s*\\(\\s*haftungsbeschr(?:ä|ae)nkt\\s*\\)");
        put("gGmbH", "\\bgGmbH\\b");
        put("GmbH", "\\bGmbH\\b");
        put("KGaA", "\\bKGaA\\b");
        put("AG", "\\bAG\\b");
        put("SE", "\\bSE\\b");
        put("KG", "\\bKG\\b");
        put("OHG", "\\boHG\\b|\\bOHG\\b");
        put("GbR", "\\bGbR\\b|\\bGdbR\\b");
        put("eG", "\\beG\\b|\\beingetragene\\s+Genossenschaft\\b");
        put("e.K.", "\\be\\.\\s?K(?:fm|fr)?\\.");
        put("e.V.", "\\be\\.\\s?V\\.");
        put("UG", "\\bUG\\b");
    }

    private LegalFormRule() {}

    /**
     * @return the form that appears earliest in the text; at the same position the longest wins, so
     *     "Muster GmbH &amp; Co. KG" never comes back as plain "GmbH"
     */
    static Optional<String> findIn(String text) {
        String best = null;
        int bestStart = Integer.MAX_VALUE;
        int bestLength = 0;
        for (Map.Entry<String, Pattern> form : FORMS.entrySet()) {
            Matcher matcher = form.getValue().matcher(text);
            if (!matcher.find()) {
                continue;
            }
            int length = matcher.end() - matcher.start();
            if (matcher.start() < bestStart || (matcher.start() == bestStart && length > bestLength)) {
                best = form.getKey();
                bestStart = matcher.start();
                bestLength = length;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * The long forms are matched case-insensitively, because an all-caps Impressum writes GMBH. The short ones
     * are not: a case-insensitive KG would read every "50 kg" on a logistics page as a legal form.
     */
    private static void put(String canonical, String regex) {
        boolean unambiguous = canonical.length() > 3 || canonical.contains(".");
        FORMS.put(canonical, Pattern.compile(regex, unambiguous ? Pattern.CASE_INSENSITIVE : 0));
    }
}
