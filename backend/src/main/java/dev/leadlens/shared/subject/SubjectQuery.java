package dev.leadlens.shared.subject;

import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Who a subject request (Art. 15 / 17 / 21 GDPR, docs/12) is about.
 *
 * @param name the person's full name as they gave it
 * @param organizationId the company they work for, when known; erasure by name needs it, because the same name at
 *     another company is someone else
 * @param email their business email address, when they gave one
 */
public record SubjectQuery(
        String name,
        @Nullable UUID organizationId,
        @Nullable String email) {

    /** The name as it is compared: trimmed, lower case, single spaces (the same rule as the suppression keys). */
    public String normalisedName() {
        return name.trim().toLowerCase(Locale.GERMAN).replaceAll("\\s+", " ");
    }

    public @Nullable String normalisedEmail() {
        if (email == null || email.isBlank()) {
            return null;
        }
        return email.trim().toLowerCase(Locale.ROOT).replaceFirst("^mailto:", "");
    }
}
