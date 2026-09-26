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
