package dev.leadlens.compliance;

/**
 * The suppression list of docs/12, read side (S3-02): what must never be shown or exported. The entries are written
 * by the suppression list and the subject requests (S3-03, S3-05).
 */
public interface Suppressions {

    /**
     * A snapshot of the list for one export or check. The list is small (people who objected), so it is read once and
     * matched in memory rather than asked once per value.
     */
    Matcher matcher();

    @FunctionalInterface
    interface Matcher {

        boolean isSuppressed(SuppressionKind kind, String value);
    }
}
