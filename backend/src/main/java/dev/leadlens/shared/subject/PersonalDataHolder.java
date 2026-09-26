package dev.leadlens.shared.subject;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A module that stores personal data about a person answers subject requests for its own tables (S3-05): it finds
 * everything about the person for an access request and erases it for an erasure request. {@code compliance} runs
 * every implementation, like the retention tasks, and lives in {@code shared} for the same reason: the modules that
 * hold the data already depend on {@code compliance}, so it cannot call them directly.
 *
 * <p>Erasure runs in the order of {@code @Order}: the holders that find their rows through the person (lead notes, raw
 * documents) come before {@code organization}, which deletes the person itself.
 */
public interface PersonalDataHolder {

    /** A stable name for the export and the audit, e.g. {@code person}. */
    String name();

    /** Everything this module stores about the subject, one map per record, ready for a JSON export. */
    List<Map<String, Object>> find(SubjectQuery subject);

    /**
     * Deletes, or redacts where the row itself must stay, what this module stores about the subject. By name only
     * at {@link SubjectQuery#organizationId()}; by email everywhere.
     */
    Erasure erase(SubjectQuery subject);

    /**
     * @param rows rows deleted or redacted
     * @param organizationIds the companies the person was found at, so they can be suppressed there
     */
    record Erasure(int rows, Set<UUID> organizationIds) {

        public static Erasure none() {
            return new Erasure(0, Set.of());
        }
    }
}
