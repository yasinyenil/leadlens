package dev.leadlens.lead.internal;

import dev.leadlens.lead.internal.LeadRepository.Cursor;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Encodes where a page stopped. Opaque to the client on purpose: the sort key is a score plus an id today and will
 * gain fields in S2-06, and a client that parsed it would break when it does.
 */
final class LeadCursor {

    private LeadCursor() {}

    static String encode(int score, UUID id) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString((score + ":" + id).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @throws IllegalArgumentException when the cursor is not one we issued, so the client gets a 400 rather than
     *     silently starting from the top
     */
    static Optional<Cursor> decode(@Nullable String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return Optional.empty();
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int separator = decoded.indexOf(':');
            return Optional.of(new Cursor(
                    Integer.parseInt(decoded.substring(0, separator)),
                    UUID.fromString(decoded.substring(separator + 1))));
        } catch (RuntimeException notOurs) {
            throw new IllegalArgumentException("Invalid cursor");
        }
    }
}
