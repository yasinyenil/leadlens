package dev.leadlens.extraction.rules;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The German VAT identification number (docs/09 §1), with the checksum docs/09 §2 validates against. */
final class VatIdRule {

    private static final Pattern VAT_ID = Pattern.compile("\\bDE\\s?(\\d{9})\\b", Pattern.CASE_INSENSITIVE);

    private VatIdRule() {}

    static Optional<String> findIn(String text) {
        Matcher matcher = VAT_ID.matcher(text);
        while (matcher.find()) {
            String candidate = "DE" + matcher.group(1);
            if (hasValidChecksum(candidate)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    /**
     * The ISO 7064 MOD 11,10 checksum the Bundeszentralamt für Steuern uses. Worth doing: it rejects both a typo on
     * the page and a number the LLM invented, and a nine-digit run in a text is otherwise a weak signal.
     */
    static boolean hasValidChecksum(String vatId) {
        String normalised = vatId.toUpperCase(Locale.ROOT).replace(" ", "");
        if (!normalised.matches("DE\\d{9}")) {
            return false;
        }
        String digits = normalised.substring(2);
        int product = 10;
        for (int i = 0; i < 8; i++) {
            int sum = (Character.getNumericValue(digits.charAt(i)) + product) % 10;
            if (sum == 0) {
                sum = 10;
            }
            product = (2 * sum) % 11;
        }
        int checkDigit = (11 - product) % 10;
        return checkDigit == Character.getNumericValue(digits.charAt(8));
    }
}
