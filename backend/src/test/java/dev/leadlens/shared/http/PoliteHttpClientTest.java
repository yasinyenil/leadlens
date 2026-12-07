package dev.leadlens.shared.http;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Unit tests against a local WireMock server: no Docker, no internet. A fake clock and a recording sleeper make the
 * rate limit and the backoff observable without waiting for them.
 */
class PoliteHttpClientTest {

    private WireMockServer server;
    private MeterRegistry meters;
    private RecordingSleeper sleeper;
    private MutableClock clock;

    @BeforeEach
    void startServer() {
        server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
        meters = new SimpleMeterRegistry();
        sleeper = new RecordingSleeper();
        clock = new MutableClock(Instant.parse("2026-09-24T08:00:00Z"));
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    @Test
    void get_allowedByRobots_returnsTheBody() {
        stubRobots("User-agent: *\nDisallow: /private\n");
        server.stubFor(get(urlEqualTo("/impressum"))
                .willReturn(aResponse().withStatus(200).withBody("<html>Impressum</html>")));

        FetchResponse response = client().get(uri("/impressum"));

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.body()).contains("Impressum");
    }

    @Test
    void get_disallowedByRobots_isRejectedWithoutFetching() {
        stubRobots("User-agent: *\nDisallow: /private\n");

        assertThatThrownBy(() -> client().get(uri("/private/data"))).isInstanceOf(RobotsDisallowedException.class);

        server.verify(0, getRequestedFor(urlEqualTo("/private/data")));
        assertThat(meters.find("leadlens.http.robots.blocked").counter().count())
                .isEqualTo(1);
    }

    @Test
    void get_disallowedForOurAgentOnly_isRejected() {
        stubRobots("User-agent: LeadLensBot\nDisallow: /\n\nUser-agent: *\nAllow: /\n");

        assertThatThrownBy(() -> client().get(uri("/impressum"))).isInstanceOf(RobotsDisallowedException.class);
    }

    @Test
    void get_apiHostDisallowedByRobots_fetchesWithoutReadingRobotsTxt() {
        // what overpass-api.de really serves (ADR-0014)
        stubRobots("User-agent: *\nDisallow: /api/\n");
        server.stubFor(get(urlEqualTo("/api/status"))
                .willReturn(aResponse().withStatus(200).withBody("ok")));

        FetchResponse response = apiClient().get(uri("/api/status"));

        assertThat(response.isSuccess()).isTrue();
        server.verify(0, getRequestedFor(urlEqualTo("/robots.txt")));
    }

    @Test
    void post_apiHostDisallowedByRobots_sendsTheQuery() {
        stubRobots("User-agent: *\nDisallow: /api/\n");
        server.stubFor(post(urlEqualTo("/api/interpreter"))
                .willReturn(aResponse().withStatus(200).withBody("{}")));

        FetchResponse response = apiClient().post(uri("/api/interpreter"), "data=[out:json];", "text/plain");

        assertThat(response.isSuccess()).isTrue();
        server.verify(1, postRequestedFor(urlEqualTo("/api/interpreter")));
    }

    @Test
    void get_apiHost_stillKeepsTheHostDelay() {
        server.stubFor(get(urlEqualTo("/api/a")).willReturn(aResponse().withStatus(200)));
        server.stubFor(get(urlEqualTo("/api/b")).willReturn(aResponse().withStatus(200)));
        PoliteHttpClient client = apiClient();

        client.get(uri("/api/a"));
        client.get(uri("/api/b"));

        // only the rate limit is left; robots.txt was never involved, so there is no Crawl-delay either
        assertThat(sleeper.slept).containsExactly(Duration.ofSeconds(5));
    }

    @Test
    void get_otherHostWhileApiHostsConfigured_stillHonoursRobots() {
        stubRobots("User-agent: *\nDisallow: /private\n");
        PoliteHttpClient client = new PoliteHttpClient(
                properties("crawler@leadlens.test", Duration.ofSeconds(30), Set.of("overpass-api.de")),
                meters,
                sleeper,
                clock);

        assertThatThrownBy(() -> client.get(uri("/private/data"))).isInstanceOf(RobotsDisallowedException.class);
    }

    @Test
    void get_withHeaders_sendsThemButKeepsOurUserAgent() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(
                get(urlEqualTo("/jobs")).willReturn(aResponse().withStatus(200).withBody("{}")));

        client().get(uri("/jobs"), Map.of("X-API-Key", "jobboerse-jobsuche", "User-Agent", "Mozilla/5.0"));

        server.verify(getRequestedFor(urlEqualTo("/jobs"))
                .withHeader("X-API-Key", equalTo("jobboerse-jobsuche"))
                .withHeader("User-Agent", equalTo("LeadLensBot/1.0 (+mailto:crawler@leadlens.test)")));
    }

    @Test
    void get_robotsMissing_allowsEverything() {
        server.stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse().withStatus(404)));
        server.stubFor(get(urlEqualTo("/impressum"))
                .willReturn(aResponse().withStatus(200).withBody("ok")));

        assertThat(client().get(uri("/impressum")).isSuccess()).isTrue();
    }

    @Test
    void get_robotsServerError_blocksEverything() {
        server.stubFor(get(urlEqualTo("/robots.txt")).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> client().get(uri("/impressum"))).isInstanceOf(RobotsDisallowedException.class);
    }

    @Test
    void get_secondCall_reusesTheCachedRobotsTxt() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(get(urlMatching("/page.*"))
                .willReturn(aResponse().withStatus(200).withBody("ok")));
        PoliteHttpClient client = client();

        client.get(uri("/page1"));
        client.get(uri("/page2"));

        server.verify(1, getRequestedFor(urlEqualTo("/robots.txt")));
    }

    @Test
    void get_afterRobotsCacheExpired_refetchesRobotsTxt() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(get(urlMatching("/page.*"))
                .willReturn(aResponse().withStatus(200).withBody("ok")));
        PoliteHttpClient client = client();

        client.get(uri("/page1"));
        clock.advance(Duration.ofHours(25));
        client.get(uri("/page2"));

        server.verify(2, getRequestedFor(urlEqualTo("/robots.txt")));
    }

    @Test
    void get_everyRequest_sendsTheIdentifyingUserAgent() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(get(urlEqualTo("/impressum"))
                .willReturn(aResponse().withStatus(200).withBody("ok")));

        client().get(uri("/impressum"));

        server.verify(getRequestedFor(urlEqualTo("/impressum"))
                .withHeader("User-Agent", equalTo("LeadLensBot/1.0 (+mailto:crawler@leadlens.test)")));
    }

    @Test
    void get_withoutContactEmail_refusesToFetch() {
        PoliteHttpClient anonymous = new PoliteHttpClient(propertiesWithContact(""), meters, sleeper, clock);

        assertThatThrownBy(() -> anonymous.get(uri("/impressum")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LEADLENS_CRAWLER_CONTACT_EMAIL");
    }

    @Test
    void get_sameHostTwice_waitsTheConfiguredDelay() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(get(urlMatching("/page.*"))
                .willReturn(aResponse().withStatus(200).withBody("ok")));
        PoliteHttpClient client = client();

        client.get(uri("/page1"));
        client.get(uri("/page2"));

        // robots.txt and /page1 are back to back, then the 5 s delay kicks in
        assertThat(sleeper.slept).contains(Duration.ofSeconds(5));
    }

    @Test
    void get_429WithRetryAfter_waitsExactlyThatLongAndSucceeds() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(get(urlEqualTo("/jobs"))
                .inScenario("throttled")
                .whenScenarioStateIs("Started")
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "7"))
                .willSetStateTo("calm"));
        server.stubFor(get(urlEqualTo("/jobs"))
                .inScenario("throttled")
                .whenScenarioStateIs("calm")
                .willReturn(aResponse().withStatus(200).withBody("jobs")));

        FetchResponse response = client().get(uri("/jobs"));

        assertThat(response.isSuccess()).isTrue();
        assertThat(sleeper.slept).contains(Duration.ofSeconds(7));
        assertThat(meters.find("leadlens.http.retries").counter().count()).isEqualTo(1);
    }

    @Test
    void get_429WithAbsurdRetryAfter_givesUpInsteadOfHoldingAWorker() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(
                get(urlEqualTo("/jobs")).willReturn(aResponse().withStatus(429).withHeader("Retry-After", "3600")));

        FetchResponse response = client().get(uri("/jobs"));

        assertThat(response.status()).isEqualTo(429);
        assertThat(sleeper.slept).doesNotContain(Duration.ofSeconds(3600));
    }

    @Test
    void get_serverError_retriesWithBackoffOfAtLeastTheHostDelayAndReturnsTheLastResponse() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(get(urlEqualTo("/flaky")).willReturn(aResponse().withStatus(503)));

        FetchResponse response = client().get(uri("/flaky"));

        assertThat(response.status()).isEqualTo(503);
        server.verify(4, getRequestedFor(urlEqualTo("/flaky"))); // first attempt + 3 retries
        // 2s, 4s, 8s, but never shorter than the host's own delay: a busy server that is asked again two seconds
        // later only answers 429 again, which is how the first NRW runs failed (S3-14)
        assertThat(sleeper.slept).contains(Duration.ofSeconds(5), Duration.ofSeconds(8));
    }

    @Test
    void get_gatewayTimeout_isRetriedNoSoonerThanTheHostDelay() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(get(urlEqualTo("/busy")).willReturn(aResponse().withStatus(504)));

        FetchResponse response = client().get(uri("/busy"));

        assertThat(response.status()).isEqualTo(504);
        // Overpass answers 504 "the server is probably too busy" for a statement it answers fine a minute later:
        // measured over DE-BW, the same one gave 200 in 23 s, 200 in 18 s and 504 in 12 s with all slots free. So it
        // is worth asking again, but never two seconds later -- the retry waits at least the host delay (S3-19).
        server.verify(4, getRequestedFor(urlEqualTo("/busy")));
        assertThat(sleeper.slept).allMatch(slept -> slept.compareTo(Duration.ofSeconds(5)) >= 0);
    }

    @Test
    void get_notFound_isReturnedToTheCallerWithoutRetrying() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(get(urlEqualTo("/gone")).willReturn(aResponse().withStatus(404)));

        FetchResponse response = client().get(uri("/gone"));

        assertThat(response.status()).isEqualTo(404);
        server.verify(1, getRequestedFor(urlEqualTo("/gone")));
        assertThat(meters.find("leadlens.http.requests")
                        .tag("outcome", "client_error")
                        .counter()
                        .count())
                .isEqualTo(1);
    }

    @Test
    void get_pageInIso88591_isDecodedWithTheDeclaredCharset() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(get(urlEqualTo("/impressum"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/html; charset=ISO-8859-1")
                        .withBody(
                                "Geschäftsführer: Max Müller".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1))));

        FetchResponse response = client().get(uri("/impressum"));

        // Many German Impressum pages are still served as ISO-8859-1; decoding as UTF-8 would mangle the umlauts
        assertThat(response.body()).isEqualTo("Geschäftsführer: Max Müller");
    }

    @Test
    void get_successfulRequest_recordsDurationAndOutcomeMetrics() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(get(urlEqualTo("/impressum"))
                .willReturn(aResponse().withStatus(200).withBody("ok")));

        client().get(uri("/impressum"));

        assertThat(meters.find("leadlens.http.requests")
                        .tag("outcome", "success")
                        .counter()
                        .count())
                .isEqualTo(2); // robots.txt and the page
        assertThat(meters.find("leadlens.http.request.duration").timer().count())
                .isEqualTo(2);
    }

    @Test
    void get_robotsAsksForALongerCrawlDelay_theSiteWins() {
        stubRobots("User-agent: *\nAllow: /\nCrawl-delay: 12\n");
        server.stubFor(get(urlMatching("/page.*"))
                .willReturn(aResponse().withStatus(200).withBody("ok")));
        PoliteHttpClient client = client();

        client.get(uri("/page1"));
        client.get(uri("/page2"));

        // 12 s beats the configured 5 s: robots.txt may ask us to slow down (docs/08, S1-06)
        assertThat(sleeper.slept).contains(Duration.ofSeconds(12)).doesNotContain(Duration.ofSeconds(5));
    }

    @Test
    void get_robotsAsksForAShorterCrawlDelay_ourOwnLimitWins() {
        stubRobots("User-agent: *\nAllow: /\nCrawl-delay: 1\n");
        server.stubFor(get(urlMatching("/page.*"))
                .willReturn(aResponse().withStatus(200).withBody("ok")));
        PoliteHttpClient client = client();

        client.get(uri("/page1"));
        client.get(uri("/page2"));

        // robots.txt may never make us faster than our own politeness budget
        assertThat(sleeper.slept).contains(Duration.ofSeconds(5));
    }

    @Test
    void get_robotsAsksForAVeryLongCrawlDelay_isCapped() {
        stubRobots("User-agent: *\nAllow: /\nCrawl-delay: 120\n");
        server.stubFor(get(urlMatching("/page.*"))
                .willReturn(aResponse().withStatus(200).withBody("ok")));
        PoliteHttpClient client = new PoliteHttpClient(
                propertiesWithContact("crawler@leadlens.test", Duration.ofSeconds(30)), meters, sleeper, clock);

        client.get(uri("/page1"));
        client.get(uri("/page2"));

        // crawler-commons already refuses a host asking for more than 300 s, so the cap only has to handle the
        // range below that: 120 s is a real value some sites publish, and 30 s is what we are willing to hold
        assertThat(sleeper.slept).contains(Duration.ofSeconds(30)).doesNotContain(Duration.ofSeconds(120));
    }

    // --- SSRF guard and redirects -------------------------------------------------

    @Test
    void get_productionGuardAndLocalhost_isBlockedWithoutFetching() {
        PoliteHttpClient client =
                new PoliteHttpClient(properties(), meters, sleeper, clock, AddressGuard.publicInternetOnly());

        assertThatThrownBy(() -> client.get(uri("/impressum"))).isInstanceOf(BlockedAddressException.class);
        assertThat(server.getAllServeEvents()).isEmpty();
    }

    @Test
    void get_redirect_isFollowed() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(
                get(urlEqualTo("/old")).willReturn(aResponse().withStatus(301).withHeader("Location", "/new")));
        server.stubFor(
                get(urlEqualTo("/new")).willReturn(aResponse().withStatus(200).withBody("moved here")));

        FetchResponse response = client().get(uri("/old"));

        assertThat(response.isSuccess()).isTrue();
        assertThat(response.body()).isEqualTo("moved here");
        // every hop waits for the host's slot like any other request
        assertThat(sleeper.slept).contains(Duration.ofSeconds(5));
    }

    @Test
    void get_redirectToBlockedAddress_isNotFollowed() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(get(urlEqualTo("/page"))
                .willReturn(aResponse().withStatus(302).withHeader("Location", "/internal/metadata")));
        server.stubFor(
                get(urlEqualTo("/internal/metadata")).willReturn(aResponse().withStatus(200)));
        AddressGuard blocksInternal = target -> {
            if (target.getPath().startsWith("/internal")) {
                throw new BlockedAddressException(target, "test");
            }
        };
        PoliteHttpClient client = new PoliteHttpClient(properties(), meters, sleeper, clock, blocksInternal);

        assertThatThrownBy(() -> client.get(uri("/page"))).isInstanceOf(BlockedAddressException.class);
        server.verify(0, getRequestedFor(urlEqualTo("/internal/metadata")));
    }

    @Test
    void get_endlessRedirects_failsAfterTheLimit() {
        stubRobots("User-agent: *\nAllow: /\n");
        server.stubFor(
                get(urlEqualTo("/loop")).willReturn(aResponse().withStatus(302).withHeader("Location", "/loop")));

        assertThatThrownBy(() -> client().get(uri("/loop")))
                .isInstanceOf(PoliteHttpException.class)
                .hasMessageContaining("redirected more than");
        server.verify(PoliteHttpClient.MAX_REDIRECTS + 1, getRequestedFor(urlEqualTo("/loop")));
    }

    @Test
    void post_seeOther_continuesWithGet() {
        server.stubFor(post(urlEqualTo("/api/query"))
                .willReturn(aResponse().withStatus(303).withHeader("Location", "/api/result")));
        server.stubFor(get(urlEqualTo("/api/result"))
                .willReturn(aResponse().withStatus(200).withBody("result")));

        FetchResponse response = apiClient().post(uri("/api/query"), "q", "text/plain");

        assertThat(response.body()).isEqualTo("result");
        server.verify(postRequestedFor(urlEqualTo("/api/query")));
        server.verify(getRequestedFor(urlEqualTo("/api/result")));
    }

    // --- helpers ---------------------------------------------------------------

    private PoliteHttpClient client() {
        return new PoliteHttpClient(properties(), meters, sleeper, clock);
    }

    /** WireMock listens on localhost, so localhost plays the API host. */
    private PoliteHttpClient apiClient() {
        return new PoliteHttpClient(
                properties("crawler@leadlens.test", Duration.ofSeconds(30), Set.of("localhost")),
                meters,
                sleeper,
                clock);
    }

    private PoliteHttpProperties properties() {
        return propertiesWithContact("crawler@leadlens.test");
    }

    private PoliteHttpProperties propertiesWithContact(String contactEmail) {
        return propertiesWithContact(contactEmail, Duration.ofSeconds(30));
    }

    private PoliteHttpProperties propertiesWithContact(String contactEmail, Duration maxCrawlDelay) {
        return properties(contactEmail, maxCrawlDelay, Set.of());
    }

    private PoliteHttpProperties properties(String contactEmail, Duration maxCrawlDelay, Set<String> apiHosts) {
        return new PoliteHttpProperties(
                contactEmail,
                "LeadLensBot/1.0 (+mailto:{contact})",
                Duration.ofSeconds(5),
                Map.of(),
                3,
                Duration.ofSeconds(60),
                maxCrawlDelay,
                Duration.ofHours(24),
                Duration.ofSeconds(10),
                Duration.ofSeconds(30),
                Map.of(),
                apiHosts);
    }

    private void stubRobots(String body) {
        server.stubFor(get(urlEqualTo("/robots.txt"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "text/plain")
                        .withBody(body)));
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + server.port() + path);
    }

    private static final class RecordingSleeper implements Sleeper {
        private final List<Duration> slept = new ArrayList<>();

        @Override
        public void sleep(Duration duration) {
            slept.add(duration);
        }
    }

    /** A clock the test can move, so the 24 h robots cache can expire in a millisecond. */
    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }
    }
}
