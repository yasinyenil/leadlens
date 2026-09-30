package dev.leadlens.collection.internal.osm;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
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
 *
 * <p>It also names the server that answered, as {@code Announced endpoint: lambert.openstreetmap.de/}. That line
 * matters: {@code overpass-api.de} is two independent servers behind one name, {@code lambert} with four slots and
 * {@code gall} with two, each with its own load. Reading the slots of one and then sending the query to the other is
 * how a run waited politely and was refused anyway (S3-19).
 */
final class OverpassSlots {

    private static final Pattern AVAILABLE_NOW = Pattern.compile("(\\d+) slots? available now");
    private static final Pattern AVAILABLE_IN = Pattern.compile("in (-?\\d+) seconds");
    private static final Pattern ANNOUNCED = Pattern.compile("Announced endpoint:\\s*([A-Za-z0-9.-]+)");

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

    /**
     * The host that answered, so the query can be sent to the same one rather than to whichever of the two servers
     * behind {@code overpass-api.de} the next connection happens to reach.
     *
     * @return the announced host name, or empty when the instance does not announce one
     */
    static Optional<String> announcedHost(String status) {
        Matcher announced = ANNOUNCED.matcher(status);
        if (!announced.find()) {
            return Optional.empty();
        }
        String host = announced.group(1).toLowerCase(Locale.ROOT);
        return host.isBlank() ? Optional.empty() : Optional.of(host);
    }

    /** The same interpreter URL, but on the given host. */
    static String interpreterOn(String interpreterEndpoint, String host) {
        java.net.URI uri = java.net.URI.create(interpreterEndpoint);
        return uri.getScheme() + "://" + host + (uri.getPort() > 0 ? ":" + uri.getPort() : "") + uri.getPath();
    }

    /** The status resource of the instance this interpreter belongs to. */
    static String statusEndpointOf(String interpreterEndpoint) {
        return interpreterEndpoint.endsWith("/interpreter")
                ? interpreterEndpoint.substring(0, interpreterEndpoint.length() - "/interpreter".length()) + "/status"
                : interpreterEndpoint;
    }
}
