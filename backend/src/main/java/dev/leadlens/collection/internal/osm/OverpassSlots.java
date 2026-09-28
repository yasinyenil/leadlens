package dev.leadlens.collection.internal.osm;

import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads {@code /api/status}, the endpoint the Overpass instance offers so a client can wait instead of being
 * refused (S3-14). The instance allows a fixed number of queries at a time per IP ("Rate limit: 2") and answers
 * 429 while they are busy, which is what made the first NRW runs fail.
 *
 * <p>The answer is plain text, e.g.
 *
 * <pre>
 * Rate limit: 2
 * 2 slots available now.
 * </pre>
 *
 * or, when they are taken, {@code Slot available after: 2026-09-28T10:05:16Z, in 42 seconds.}
 */
final class OverpassSlots {

    private static final Pattern AVAILABLE_NOW = Pattern.compile("(\\d+) slots? available now");
    private static final Pattern AVAILABLE_IN = Pattern.compile("in (-?\\d+) seconds");

    private OverpassSlots() {}

    /**
     * How long to wait before asking the next query.
     *
     * @param status the body of {@code /api/status}
     * @return {@link Duration#ZERO} when a slot is free now, or the shortest wait the instance announced
     */
    static Duration waitFor(String status) {
        Matcher now = AVAILABLE_NOW.matcher(status);
        if (now.find() && Integer.parseInt(now.group(1)) > 0) {
            return Duration.ZERO;
        }
        Matcher in = AVAILABLE_IN.matcher(status);
        long shortest = Long.MAX_VALUE;
        while (in.find()) {
            shortest = Math.min(shortest, Long.parseLong(in.group(1)));
        }
        if (shortest == Long.MAX_VALUE || shortest <= 0) {
            // Either no slot line at all (an instance that does not report status) or one that is free again.
            return Duration.ZERO;
        }
        return Duration.ofSeconds(shortest);
    }

    /** The status resource of the instance this interpreter belongs to. */
    static String statusEndpointOf(String interpreterEndpoint) {
        return interpreterEndpoint.endsWith("/interpreter")
                ? interpreterEndpoint.substring(0, interpreterEndpoint.length() - "/interpreter".length()) + "/status"
                : interpreterEndpoint;
    }
}
