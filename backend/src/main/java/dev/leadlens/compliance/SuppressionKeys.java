package dev.leadlens.compliance;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

/**
 * How a suppressed value is stored and compared (docs/12: the list is hashed, so it does not itself become a list of
 * the people who asked not to be contacted). Every value is normalised first, so "WWW.Rheinlager.DE" and
 * "rheinlager.de" are the same entry.
 */
public final class SuppressionKeys {

    private SuppressionKeys() {}

    /** SHA-256 of {@code kind:normalised value}, hex. */
    public static String hash(SuppressionKind kind, String value) {
        String normalised = kind.name() + ":" + normalise(kind, value);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(normalised.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing from this JVM", e);
        }
    }

    public static String register(String court, String number) {
        return court + "|" + number;
    }

    public static String person(String fullName, UUID organizationId) {
        return fullName + "|" + organizationId;
    }

    /**
     * A masked form of a value, enough for the operator to recognise an entry and too little to read it back:
     * {@code in…@rheinlager.de}, {@code rh…er.de}, {@code +49 … 23}, {@code Krefeld HRB …34}, {@code M. M.}.
     */
    public static String hint(SuppressionKind kind, String value) {
        String text = normalise(kind, value);
        return switch (kind) {
            case DOMAIN -> {
                int dot = text.lastIndexOf('.');
                String name = dot > 0 ? text.substring(0, dot) : text;
                String tld = dot > 0 ? text.substring(dot) : "";
                yield (name.length() <= 4
                                ? name.charAt(0) + "…"
                                : name.substring(0, 2) + "…" + name.substring(name.length() - 2))
                        + tld;
            }
            case EMAIL -> {
                int at = text.indexOf('@');
                String local = at > 0 ? text.substring(0, at) : text;
                yield (local.length() <= 2 ? local.charAt(0) + "…" : local.substring(0, 2) + "…")
                        + (at > 0 ? text.substring(at) : "");
            }
            case PHONE ->
                (text.length() > 4 ? text.substring(0, 3) : "") + " … "
                        + text.substring(Math.max(0, text.length() - 2));
            case ORG_REGISTER -> {
                String[] parts = text.split("\\|", 2);
                String number = parts.length > 1 ? parts[1] : "";
                String prefix = number.replaceAll("[0-9].*$", "").trim().toUpperCase(Locale.ROOT);
                String digits = number.replaceAll("[^0-9]", "");
                yield capitalise(parts[0]) + " " + (prefix.isEmpty() ? "" : prefix + " ") + "…"
                        + digits.substring(Math.max(0, digits.length() - 2));
            }
            case PERSON_NAME_ORG -> {
                String name = text.split("\\|", 2)[0];
                StringBuilder initials = new StringBuilder();
                for (String part : name.split(" ")) {
                    if (!part.isEmpty()) {
                        initials.append(Character.toUpperCase(part.charAt(0))).append(". ");
                    }
                }
                yield initials.toString().trim();
            }
        };
    }

    private static String capitalise(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    static String normalise(SuppressionKind kind, String value) {
        String text =
                value == null ? "" : value.trim().toLowerCase(Locale.GERMAN).replaceAll("\\s+", " ");
        return switch (kind) {
            case DOMAIN ->
                text.replaceFirst("^[a-z]+://", "").replaceFirst("[/?#].*$", "").replaceFirst("^www\\.", "");
            case EMAIL -> text.replaceFirst("^mailto:", "");
            case PHONE -> text.replaceAll("[^0-9+]", "");
            case ORG_REGISTER, PERSON_NAME_ORG -> text.replace(" |", "|").replace("| ", "|");
        };
    }
}
