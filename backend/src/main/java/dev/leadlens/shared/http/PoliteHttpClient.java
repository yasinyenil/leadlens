package dev.leadlens.shared.http;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The only way out to the internet (CLAUDE.md, docs/08). It enforces what makes this project legally defensible:
 * an identifying User-Agent with a contact address, a per-host rate limit, robots.txt for crawled sites (not for the
 * documented APIs of ADR-0014), and backoff that honours {@code Retry-After} instead of hammering a struggling server.
 *
 * <p>Built on the JDK {@link HttpClient} rather than Spring's {@code RestClient}: retries, status inspection and
 * redirect policy need low-level control here. Typed API clients (S2-01) can still use RestClient on top.
 */
public class PoliteHttpClient {

    private static final Logger log = LoggerFactory.getLogger(PoliteHttpClient.class);

    /** Browsers stop at 20; a company website that needs more than five is broken or a trap. */
    static final int MAX_REDIRECTS = 5;

    private final HttpClient http;
    private final PoliteHttpProperties properties;
    private final MeterRegistry meters;
    private final Sleeper sleeper;
    private final Clock clock;
    private final RobotsCache robots;
    private final AddressGuard addressGuard;
    private final Map<String, Object> hostLocks = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastRequestPerHost = new ConcurrentHashMap<>();

    /** The production client: public internet only (see {@link AddressGuard}). */
    public PoliteHttpClient(PoliteHttpProperties properties, MeterRegistry meters) {
        this(properties, meters, AddressGuard.publicInternetOnly());
    }

    /** With another address guard, e.g. {@link AddressGuard#unrestrictedForTests()} for a stub server on localhost. */
    public PoliteHttpClient(PoliteHttpProperties properties, MeterRegistry meters, AddressGuard addressGuard) {
        this(properties, meters, Sleeper.real(), Clock.systemUTC(), addressGuard);
    }

    PoliteHttpClient(PoliteHttpProperties properties, MeterRegistry meters, Sleeper sleeper, Clock clock) {
        this(properties, meters, sleeper, clock, AddressGuard.unrestrictedForTests());
    }

    PoliteHttpClient(
            PoliteHttpProperties properties,
            MeterRegistry meters,
            Sleeper sleeper,
            Clock clock,
            AddressGuard addressGuard) {
        this.properties = properties;
        this.meters = meters;
        this.sleeper = sleeper;
        this.clock = clock;
        this.addressGuard = addressGuard;
        // Redirects are followed by hand in exchange(): every hop goes through the address guard and the rate limit.
        // The JDK's own NORMAL policy would follow a 302 to http://127.0.0.1:8000/ without asking anyone.
        this.http = HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.robots = new RobotsCache(clock, properties.robotsCacheTtl(), userAgentName());
    }

    /**
     * Fetches a URL politely.
     *
     * @throws RobotsDisallowedException if robots.txt forbids it (never for a configured API host, ADR-0014)
     * @throws PoliteHttpException on network failure or exhausted retries
     */
    public FetchResponse get(URI uri) {
        return get(uri, Map.of());
    }

    /**
     * Fetches a URL politely with extra request headers, e.g. the documented {@code X-API-Key} of the Jobsuche API.
     * The User-Agent cannot be overridden this way: it is what makes us reachable (docs/12).
     */
    public FetchResponse get(URI uri, Map<String, String> headers) {
        addressGuard.check(uri); // before robots.txt: a blocked host gets no request at all, not even for robots.txt
        checkRobots(uri);
        return send(uri, null, headers);
    }

    /**
     * Posts a body politely, for APIs that take long queries (Overpass QL does not fit in a URL).
     *
     * @throws RobotsDisallowedException if robots.txt forbids it (never for a configured API host, ADR-0014)
     * @throws PoliteHttpException on network failure or exhausted retries
     */
    public FetchResponse post(URI uri, String body, String contentType) {
        return post(uri, body, contentType, Map.of());
    }

    /** Like {@link #post(URI, String, String)}, with headers an API needs (a key, a field mask; S3-10). */
    public FetchResponse post(URI uri, String body, String contentType, Map<String, String> headers) {
        addressGuard.check(uri); // before robots.txt: a blocked host gets no request at all, not even for robots.txt
        checkRobots(uri);
        return send(uri, new Body(body, contentType), headers);
    }

    /** Whether robots.txt allows this URL for our user agent. Fetches and caches robots.txt on first use. */
    public boolean isAllowed(URI uri) {
        return robots.rulesFor(uri, this::fetch).isAllowed(uri.toString());
    }

    /** The User-Agent every request carries, e.g. for logging or for an API that wants it as a parameter. */
    public String userAgent() {
        return properties.userAgent();
    }

    /**
     * Whether this host is one of the documented APIs of ADR-0014. A caller that learns a host at runtime — Overpass
     * names the server that answered — has to check before sending anything there, because a host outside the list is
     * a crawled site whose robots.txt has not been asked (S3-19).
     */
    public boolean isKnownApiHost(String host) {
        return properties.isApiHost(host);
    }

    // --- internals ---------------------------------------------------------------

    /**
     * robots.txt governs crawling, not documented APIs (ADR-0014). An API host is exempt from this check only; the
     * rate limit, retries and User-Agent in {@link #send} apply to it like to any other host.
     */
    private void checkRobots(URI uri) {
        if (properties.isApiHost(uri.getHost())) {
            return;
        }
        if (!isAllowed(uri)) {
            meters.counter("leadlens.http.robots.blocked", "host", uri.getHost())
                    .increment();
            throw new RobotsDisallowedException(uri);
        }
    }

    /** The fetch itself: rate limit, send, retry. Used for robots.txt too, which must not re-check robots. */
    private FetchResponse fetch(URI uri) {
        return send(uri, null, Map.of());
    }

    private FetchResponse send(URI uri, @Nullable Body body, Map<String, String> headers) {
        String host = uri.getHost();
        String userAgent = properties.userAgent(); // fails fast when no contact address is configured
        Timer.Sample sample = Timer.start(meters);
        int attempt = 0;

        while (true) {
            try {
                HttpResponse<byte[]> response = exchange(uri, body, headers, userAgent);
                Duration retryIn = retryDelay(response, attempt);
                if (retryIn != null && attempt < properties.maxRetries()) {
                    attempt++;
                    meters.counter(
                                    "leadlens.http.retries",
                                    "host",
                                    host,
                                    "status",
                                    String.valueOf(response.statusCode()))
                            .increment();
                    log.info(
                            "Retrying {} in {} (attempt {}, status {})", host, retryIn, attempt, response.statusCode());
                    sleeper.sleep(retryIn);
                    continue;
                }
                record(sample, host, outcome(response.statusCode()));
                return new FetchResponse(
                        uri,
                        response.statusCode(),
                        decodeBody(response),
                        response.headers().map());
            } catch (IOException e) {
                if (attempt < properties.maxRetries()) {
                    attempt++;
                    meters.counter("leadlens.http.retries", "host", host, "status", "io")
                            .increment();
                    // Never sooner than the host's own delay. Two seconds after a refused connection is not a retry,
                    // it is the same request again, and a service that stopped answering us stays that way (S3-19).
                    sleeper.sleep(atLeastHostDelay(backoff(attempt), host));
                    continue;
                }
                record(sample, host, "failed");
                // The cause belongs in the message: this is what the dashboard shows, and "failed after 3 retries"
                // alone hid an SSL handshake failure for a whole afternoon (S3-14).
                throw new PoliteHttpException(
                        uri + " failed after " + attempt + " retries: "
                                + e.getClass().getSimpleName() + ": " + e.getMessage(),
                        e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                record(sample, host, "failed");
                throw new PoliteHttpException(uri + " was interrupted", e);
            }
        }
    }

    /**
     * One request, following up to {@link #MAX_REDIRECTS} redirects the way browsers do: 307/308 repeat the request,
     * 301/302/303 continue with a GET, and https never falls back to http. Each hop is checked by the address guard
     * and waits for its host's slot.
     */
    private HttpResponse<byte[]> exchange(URI uri, @Nullable Body body, Map<String, String> headers, String userAgent)
            throws IOException, InterruptedException {
        URI current = uri;
        Body currentBody = body;
        for (int hop = 0; ; hop++) {
            addressGuard.check(current);
            awaitSlot(current);
            HttpRequest.Builder builder = HttpRequest.newBuilder(current)
                    .timeout(properties.readTimeoutFor(current.getHost()))
                    .header("User-Agent", userAgent)
                    .header("Accept-Encoding", "gzip, deflate");
            headers.forEach((name, value) -> {
                if (!name.equalsIgnoreCase("User-Agent")) {
                    builder.header(name, value);
                }
            });
            if (currentBody == null) {
                builder.GET();
            } else {
                builder.header("Content-Type", currentBody.contentType())
                        .POST(HttpRequest.BodyPublishers.ofString(currentBody.content()));
            }
            HttpResponse<byte[]> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
            int status = response.statusCode();
            boolean redirect = status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
            if (!redirect) {
                return response;
            }
            var location = response.headers().firstValue("Location");
            if (location.isEmpty()) {
                return response;
            }
            URI next;
            try {
                next = current.resolve(location.get().trim());
            } catch (IllegalArgumentException badLocation) {
                return response;
            }
            if ("https".equalsIgnoreCase(current.getScheme()) && !"https".equalsIgnoreCase(next.getScheme())) {
                return response; // no downgrade, like the JDK's NORMAL policy
            }
            if (hop >= MAX_REDIRECTS) {
                throw new PoliteHttpException(uri + " redirected more than " + MAX_REDIRECTS + " times");
            }
            if (status != 307 && status != 308) {
                currentBody = null;
            }
            current = next;
        }
    }

    /**
     * Keeps at least the host delay between two requests to the same host. The delay is the larger of the configured
     * one and the {@code Crawl-delay} the host asks for in robots.txt: a site may ask us to slow down, never to speed
     * up. An absurd Crawl-delay is capped, because one line of robots.txt should not park a worker for an hour.
     */
    private void awaitSlot(URI uri) {
        String host = uri.getHost();
        Duration delay = properties.delayFor(host);
        Duration crawlDelay = robots.crawlDelayIfKnown(uri).orElse(Duration.ZERO);
        if (crawlDelay.compareTo(properties.maxCrawlDelay()) > 0) {
            log.info("robots.txt of {} asks for {}, capped at {}", host, crawlDelay, properties.maxCrawlDelay());
            crawlDelay = properties.maxCrawlDelay();
        }
        if (crawlDelay.compareTo(delay) > 0) {
            delay = crawlDelay;
        }
        Object lock = hostLocks.computeIfAbsent(host, key -> new Object());
        Duration wait;
        synchronized (lock) {
            Instant now = clock.instant();
            Instant last = lastRequestPerHost.get(host);
            wait = last == null ? Duration.ZERO : delay.minus(Duration.between(last, now));
            lastRequestPerHost.put(host, wait.isPositive() ? now.plus(wait) : now);
        }
        if (wait.isPositive()) {
            sleeper.sleep(wait);
        }
    }

    /**
     * The JDK client does not decompress, so gzip and deflate are handled here. The charset comes from the
     * Content-Type header, which matters for the many German pages still served as ISO-8859-1.
     */
    private static String decodeBody(HttpResponse<byte[]> response) {
        byte[] raw = response.body();
        String encoding =
                response.headers().firstValue("Content-Encoding").orElse("").toLowerCase(Locale.ROOT);
        try {
            if (encoding.contains("gzip")) {
                try (var gzip = new GZIPInputStream(new ByteArrayInputStream(raw))) {
                    raw = gzip.readAllBytes();
                }
            } else if (encoding.contains("deflate")) {
                try (var inflater = new InflaterInputStream(new ByteArrayInputStream(raw))) {
                    raw = inflater.readAllBytes();
                }
            }
        } catch (IOException e) {
            throw new PoliteHttpException("Could not decompress the response body", e);
        }
        return new String(raw, charsetOf(response));
    }

    private static Charset charsetOf(HttpResponse<byte[]> response) {
        String contentType = response.headers().firstValue("Content-Type").orElse("");
        int charsetAt = contentType.toLowerCase(Locale.ROOT).indexOf("charset=");
        if (charsetAt < 0) {
            return StandardCharsets.UTF_8;
        }
        String name = contentType.substring(charsetAt + "charset=".length()).trim();
        name = name.split(";")[0].replace("\"", "").trim();
        try {
            return Charset.forName(name);
        } catch (RuntimeException unknownCharset) {
            return StandardCharsets.UTF_8;
        }
    }

    /** How long to wait before retrying, or null when the response is final. */
    private Duration retryDelay(HttpResponse<byte[]> response, int attempt) {
        int status = response.statusCode();
        boolean retryable = status == 429 || status == 503 || (status >= 500 && status < 600);
        if (!retryable) {
            return null;
        }
        Duration afterHeader = response.headers()
                .firstValue("Retry-After")
                .map(this::parseRetryAfter)
                .orElse(null);
        if (afterHeader == null) {
            // Without a Retry-After, wait at least the host's own delay: retrying a busy Overpass after two seconds
            // only earns another 429, which is how the first NRW runs failed (S3-14).
            return atLeastHostDelay(backoff(attempt + 1), response.uri().getHost());
        }
        if (afterHeader.compareTo(properties.maxRetryAfter()) > 0) {
            return null; // the server asked for longer than we are willing to hold a worker
        }
        return afterHeader;
    }

    /** Retry-After is either seconds or an HTTP date. */
    private Duration parseRetryAfter(String value) {
        try {
            return Duration.ofSeconds(Long.parseLong(value.trim()));
        } catch (NumberFormatException notSeconds) {
            try {
                Instant until = Instant.from(java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.parse(value.trim()));
                Duration until_ = Duration.between(clock.instant(), until);
                return until_.isNegative() ? Duration.ZERO : until_;
            } catch (DateTimeParseException notADate) {
                return null;
            }
        }
    }

    private static Duration backoff(int attempt) {
        return Duration.ofSeconds((long) Math.pow(2, attempt)); // 2s, 4s, 8s
    }

    private Duration atLeastHostDelay(Duration wait, String host) {
        Duration hostDelay = properties.delayFor(host);
        return wait.compareTo(hostDelay) > 0 ? wait : hostDelay;
    }

    private void record(Timer.Sample sample, String host, String outcome) {
        sample.stop(meters.timer("leadlens.http.request.duration", "host", host, "outcome", outcome));
        meters.counter("leadlens.http.requests", "host", host, "outcome", outcome)
                .increment();
    }

    private static String outcome(int status) {
        if (status < 300) {
            return "success";
        }
        return status < 500 ? "client_error" : "server_error";
    }

    /**
     * The product token robots.txt matches against: "leadlensbot" out of the full User-Agent. crawler-commons requires
     * the token in lower case and throws otherwise.
     */
    private String userAgentName() {
        String agent = properties.userAgentTemplate();
        int slash = agent.indexOf('/');
        return (slash > 0 ? agent.substring(0, slash) : agent).toLowerCase(java.util.Locale.ROOT);
    }

    private record Body(String content, String contentType) {}
}
