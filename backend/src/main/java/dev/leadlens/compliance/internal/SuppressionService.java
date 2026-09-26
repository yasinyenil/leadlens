package dev.leadlens.compliance.internal;

import dev.leadlens.compliance.SuppressionKeys;
import dev.leadlens.compliance.SuppressionKind;
import dev.leadlens.shared.Uuids;
import dev.leadlens.shared.api.ResourceNotFoundException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The suppression list of docs/12, write side (S3-03): what must never be collected, shown or exported. Only the hash
 * and a masked hint are stored; every change is written to {@code audit_event}.
 */
@Service
@Transactional
class SuppressionService {

    private final JdbcClient jdbc;

    SuppressionService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @param organizationId required for PERSON_NAME_ORG: a person is suppressed at one company
     * @throws IllegalStateException when the value is already on the list
     */
    Entry add(SuppressionKind kind, String value, @Nullable UUID organizationId, String reason, @Nullable String user) {
        String keyed = keyedValue(kind, value, organizationId);
        UUID id = Uuids.v7();
        String hint = SuppressionKeys.hint(kind, keyed);
        try {
            jdbc.sql("""
                            insert into suppression_entry (id, kind, value_hash, reason, hint, created_by)
                            values (:id, :kind, :hash, :reason, :hint, :user)
                            """)
                    .param("id", id)
                    .param("kind", kind.name())
                    .param("hash", SuppressionKeys.hash(kind, keyed))
                    .param("reason", reason.trim())
                    .param("hint", hint)
                    .param("user", user)
                    .update();
        } catch (DuplicateKeyException already) {
            throw new IllegalStateException(
                    "This " + kind.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ')
                            + " is already on the suppression list");
        }
        audit(user, "SUPPRESSION_ADDED", id, kind);
        return find(id).orElseThrow();
    }

    /**
     * Like {@link #add}, but a value already on the list is no error: a subject request suppresses what it deleted,
     * whether or not someone listed it before. Checks first rather than catching the duplicate, which would leave the
     * caller's transaction marked for rollback.
     *
     * @return the new entry, or empty when the value was already listed
     */
    java.util.Optional<Entry> addIfAbsent(
            SuppressionKind kind, String value, @Nullable UUID organizationId, String reason, @Nullable String user) {
        String hash = SuppressionKeys.hash(kind, keyedValue(kind, value, organizationId));
        Boolean listed = jdbc.sql("select exists (select 1 from suppression_entry where value_hash = :hash)")
                .param("hash", hash)
                .query(Boolean.class)
                .single();
        if (Boolean.TRUE.equals(listed)) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(add(kind, value, organizationId, reason, user));
    }

    @Transactional(readOnly = true)
    List<Entry> list() {
        return jdbc.sql(SELECT + " order by created_at desc")
                .query((rs, n) -> row(rs))
                .list();
    }

    /**
     * Taking an entry off the list lets the pipeline collect the value again at the next sighting. It never brings
     * back what was deleted while it was on the list.
     */
    void remove(UUID id, @Nullable String user) {
        Entry entry = find(id).orElseThrow(() -> new ResourceNotFoundException("No suppression entry " + id));
        jdbc.sql("delete from suppression_entry where id = :id").param("id", id).update();
        audit(user, "SUPPRESSION_REMOVED", id, entry.kind());
    }

    private static String keyedValue(SuppressionKind kind, String value, @Nullable UUID organizationId) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Give the value to suppress");
        }
        return switch (kind) {
            case EMAIL -> {
                if (!trimmed.matches("(?i)(mailto:)?[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
                    throw new IllegalArgumentException("That is not an email address");
                }
                yield trimmed;
            }
            case PHONE -> {
                String digits = trimmed.replaceAll("[^0-9]", "");
                if (digits.length() < 6) {
                    throw new IllegalArgumentException("That is not a phone number");
                }
                if (!trimmed.startsWith("+")) {
                    // a German number as people write it: 02151 555123 → +492151555123 (the pipeline stores E.164)
                    yield "+49" + digits.replaceFirst("^0", "");
                }
                yield trimmed;
            }
            case DOMAIN -> {
                if (!trimmed.contains(".") || trimmed.contains("@")) {
                    throw new IllegalArgumentException("That is not a domain, e.g. rheinlager.de");
                }
                yield trimmed;
            }
            case ORG_REGISTER -> {
                String[] parts = trimmed.split("\\|", 2);
                if (parts.length < 2 || parts[0].isBlank() || parts[1].isBlank()) {
                    throw new IllegalArgumentException("Give the court and the number, e.g. Krefeld|HRB 1234");
                }
                yield trimmed;
            }
            case PERSON_NAME_ORG -> {
                if (organizationId == null) {
                    throw new IllegalArgumentException(
                            "A person is suppressed at one company: give its organizationId");
                }
                yield SuppressionKeys.person(trimmed, organizationId);
            }
        };
    }

    private java.util.Optional<Entry> find(UUID id) {
        return jdbc.sql(SELECT + " where id = :id")
                .param("id", id)
                .query((rs, n) -> row(rs))
                .optional();
    }

    private void audit(@Nullable String user, String action, UUID id, SuppressionKind kind) {
        jdbc.sql("""
                        insert into audit_event (id, actor, action, target, details)
                        values (:id, :actor, :action, :target, cast(:details as jsonb))
                        """)
                .param("id", Uuids.v7())
                .param("actor", user == null ? "system" : user)
                .param("action", action)
                .param("target", "suppression_entry:" + id)
                .param("details", "{\"kind\": \"" + kind.name() + "\"}")
                .update();
    }

    private static final String SELECT = "select id, kind, hint, reason, created_by, created_at from suppression_entry";

    private static Entry row(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Entry(
                rs.getObject("id", UUID.class),
                SuppressionKind.valueOf(rs.getString("kind")),
                rs.getString("hint"),
                rs.getString("reason"),
                rs.getString("created_by"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }

    /** @param hint masked, e.g. "in…@rheinlager.de"; the value itself is not stored (docs/12) */
    record Entry(
            UUID id,
            SuppressionKind kind,
            String hint,
            String reason,
            @Nullable String createdBy,
            Instant createdAt) {}
}
