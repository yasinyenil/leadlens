package dev.leadlens.compliance.internal;

import dev.leadlens.compliance.SuppressionKind;
import dev.leadlens.shared.Uuids;
import dev.leadlens.shared.subject.PersonalDataHolder;
import dev.leadlens.shared.subject.SubjectQuery;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Subject requests of docs/12 (S3-05): access (Art. 15) exports everything every module stores about a person;
 * erasure (Art. 17) and objection (Art. 21) delete it and put the person on the suppression list, so the pipeline
 * never collects them again. One transaction: an erasure happens completely or not at all. The audit records counts
 * only, never the name.
 */
@Service
@Transactional
class SubjectRequestService {

    static final String REASON = "Subject request (GDPR Art. 17/21)";

    private final List<PersonalDataHolder> holders;
    private final SuppressionService suppressions;
    private final JdbcClient jdbc;

    /** Spring sorts the list by {@code @Order}, so erasure runs in the order the holders need. */
    SubjectRequestService(List<PersonalDataHolder> holders, SuppressionService suppressions, JdbcClient jdbc) {
        this.holders = holders;
        this.suppressions = suppressions;
        this.jdbc = jdbc;
    }

    Export export(SubjectQuery subject, @Nullable String user) {
        validate(subject);
        Map<String, List<Map<String, Object>>> holdings = new LinkedHashMap<>();
        for (PersonalDataHolder holder : holders) {
            holdings.put(holder.name(), holder.find(subject));
        }
        audit(user, "SUBJECT_EXPORT", counts(holdings));
        return new Export(Instant.now(), holdings);
    }

    Deletion delete(SubjectQuery subject, @Nullable String user) {
        validate(subject);
        if (subject.organizationId() == null && subject.normalisedEmail() == null) {
            throw new IllegalArgumentException(
                    "Give the company (organizationId) or the email address: the same name elsewhere is someone else");
        }
        Map<String, Integer> deleted = new LinkedHashMap<>();
        Set<UUID> organizations = new LinkedHashSet<>();
        if (subject.organizationId() != null) {
            organizations.add(subject.organizationId());
        }
        for (PersonalDataHolder holder : holders) {
            PersonalDataHolder.Erasure erasure = holder.erase(subject);
            deleted.put(holder.name(), erasure.rows());
            organizations.addAll(erasure.organizationIds());
        }
        List<String> suppressed = new ArrayList<>();
        // by name at every company the person was found at; by email everywhere
        for (UUID organization : organizations) {
            suppressions
                    .addIfAbsent(SuppressionKind.PERSON_NAME_ORG, subject.name(), organization, REASON, user)
                    .ifPresent(entry -> suppressed.add(entry.hint()));
        }
        if (subject.normalisedEmail() != null) {
            suppressions
                    .addIfAbsent(SuppressionKind.EMAIL, subject.normalisedEmail(), null, REASON, user)
                    .ifPresent(entry -> suppressed.add(entry.hint()));
        }
        Map<String, Object> details = new LinkedHashMap<>(deleted);
        details.put("suppressed", suppressed.size());
        audit(user, "SUBJECT_DELETE", details);
        return new Deletion(deleted, suppressed);
    }

    private static void validate(SubjectQuery subject) {
        if (subject.name() == null || subject.normalisedName().length() < 3) {
            throw new IllegalArgumentException("Give the person's full name");
        }
        String email = subject.normalisedEmail();
        if (email != null && !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw new IllegalArgumentException("That is not an email address");
        }
    }

    private static Map<String, Object> counts(Map<String, List<Map<String, Object>>> holdings) {
        Map<String, Object> counts = new LinkedHashMap<>();
        holdings.forEach((name, records) -> counts.put(name, records.size()));
        return counts;
    }

    /** Names are fixed holder identifiers and the values numbers, so building the JSON by hand is safe. */
    private void audit(@Nullable String user, String action, Map<String, Object> details) {
        String json = details.entrySet().stream()
                .map(e -> "\"" + e.getKey() + "\": " + e.getValue())
                .collect(Collectors.joining(", ", "{", "}"));
        jdbc.sql("""
                        insert into audit_event (id, actor, action, target, details)
                        values (:id, :actor, :action, null, cast(:details as jsonb))
                        """)
                .param("id", Uuids.v7())
                .param("actor", user == null ? "system" : user)
                .param("action", action)
                .param("details", json)
                .update();
    }

    /** @param holdings per holder, its records about the person */
    record Export(Instant generatedAt, Map<String, List<Map<String, Object>>> holdings) {}

    /**
     * @param deleted rows deleted or redacted per holder
     * @param suppressed masked hints of the suppression entries added
     */
    record Deletion(Map<String, Integer> deleted, List<String> suppressed) {}
}
