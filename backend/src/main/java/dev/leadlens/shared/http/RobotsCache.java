package dev.leadlens.shared.http;

import crawlercommons.robots.BaseRobotRules;
import crawlercommons.robots.SimpleRobotRulesParser;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Parsed robots.txt per host, cached for {@code robotsCacheTtl} (docs/08: 24 h).
 *
 * <p>crawler-commons implements the real grammar, including wildcards and the longest-match rule (ADR-0007). A missing
 * robots.txt allows everything; a server error disallows everything, which is what the specification asks for.
 */
class RobotsCache {

    private static final Logger log = LoggerFactory.getLogger(RobotsCache.class);

    private final Map<String, Entry> cache = new ConcurrentHashMap<>();
    private final SimpleRobotRulesParser parser = new SimpleRobotRulesParser();
    private final Clock clock;
    private final Duration ttl;
    private final String userAgentName;

    RobotsCache(Clock clock, Duration ttl, String userAgentName) {
        this.clock = clock;
        this.ttl = ttl;
        this.userAgentName = userAgentName;
    }

    /**
     * @param fetcher fetches the robots.txt itself, without going through the robots check again
     */
    BaseRobotRules rulesFor(URI uri, Function<URI, FetchResponse> fetcher) {
        String origin = origin(uri);
        Entry cached = cache.get(origin);
        if (cached != null && !cached.isExpired(clock.instant())) {
            return cached.rules();
        }

        URI robotsUri = URI.create(origin + "/robots.txt");
        FetchResponse response;
        try {
            response = fetcher.apply(robotsUri);
        } catch (PoliteHttpException e) {
            // Only a failed *fetch* is treated as "no robots.txt"; a parsing bug must not silently block the crawl.
            log.warn("Could not fetch robots.txt for {}: {}", origin, e.getMessage());
            BaseRobotRules unreachable = parser.failedFetch(503);
            cache.put(origin, new Entry(unreachable, clock.instant().plus(ttl)));
            return unreachable;
        }

        BaseRobotRules rules = response.isSuccess()
                ? parser.parseContent(
                        robotsUri.toString(),
                        response.body().getBytes(StandardCharsets.UTF_8),
                        response.contentType().orElse("text/plain"),
                        List.of(userAgentName))
                // 404 -> allow all, 5xx -> disallow all; crawler-commons knows the rules
                : parser.failedFetch(response.status());

        cache.put(origin, new Entry(rules, clock.instant().plus(ttl)));
        return rules;
    }

    /**
     * The host's {@code Crawl-delay}, if robots.txt has already been read for it. Deliberately does not fetch: it is
     * consulted while a request is being sent, and fetching robots.txt there would recurse.
     */
    Optional<Duration> crawlDelayIfKnown(URI uri) {
        Entry cached = cache.get(origin(uri));
        if (cached == null || cached.isExpired(clock.instant())) {
            return Optional.empty();
        }
        long millis = cached.rules().getCrawlDelay();
        // crawler-commons reports UNSET_CRAWL_DELAY (Long.MIN_VALUE) when the host does not ask for one.
        return millis <= 0 ? Optional.empty() : Optional.of(Duration.ofMillis(millis));
    }

    private static String origin(URI uri) {
        int port = uri.getPort();
        return uri.getScheme() + "://" + uri.getHost() + (port == -1 ? "" : ":" + port);
    }

    private record Entry(BaseRobotRules rules, Instant expiresAt) {
        boolean isExpired(Instant now) {
            return now.isAfter(expiresAt);
        }
    }
}
