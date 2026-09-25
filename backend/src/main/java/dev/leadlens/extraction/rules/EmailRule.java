package dev.leadlens.extraction.rules;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Email addresses, including the obfuscations German sites use to keep harvesters out (docs/09 §1).
 *
 * <p>De-obfuscation is done in careful steps rather than one greedy replacement: turning every " at " in a page into
 * "@" would corrupt ordinary prose, so the bare-word forms only fire when what follows really looks like a domain.
 */
final class EmailRule {

    private static final Pattern BRACKETED_DOT =
            Pattern.compile("\\s*[\\[({<]\\s*(?:dot|punkt)\\s*[\\])}>]\\s*", Pattern.CASE_INSENSITIVE);

    private static final Pattern BRACKETED_AT = Pattern.compile(
            "\\s*(?:[\\[({<]\\s*(?:at|ät|aet)\\s*[\\])}>]|&#0*64;|&#x0*40;)\\s*", Pattern.CASE_INSENSITIVE);

    /** " name at company.de " — only accepted when the right-hand side already is a domain. */
    private static final Pattern BARE_AT = Pattern.compile(
            "\\b([A-Za-z0-9._%+-]+)\\s+(?:at|ät)\\s+([A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,})\\b",
            Pattern.CASE_INSENSITIVE);

    /** " info@company dot de " — the at is already resolved at this point, so the context is unambiguous. */
    private static final Pattern BARE_DOT = Pattern.compile(
            "\\b([A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+)\\s+(?:dot|punkt)\\s+([A-Za-z]{2,})\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern EMAIL =
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}");

    private EmailRule() {}

    static List<String> findIn(String text) {
        String readable = deobfuscate(text);
        LinkedHashSet<String> emails = new LinkedHashSet<>();
        EMAIL.matcher(readable).results().forEach(match -> emails.add(normalise(match.group())));
        return List.copyOf(emails);
    }

    static String deobfuscate(String text) {
        String result = BRACKETED_DOT.matcher(text).replaceAll(".");
        result = BRACKETED_AT.matcher(result).replaceAll("@");
        result = BARE_AT.matcher(result).replaceAll("$1@$2");
        return BARE_DOT.matcher(result).replaceAll("$1.$2");
    }

    /** A sentence-final "Schreiben Sie an info@firma.de." must not keep the full stop. */
    private static String normalise(String email) {
        String trimmed = email.toLowerCase(Locale.ROOT);
        while (trimmed.endsWith(".")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }
}
