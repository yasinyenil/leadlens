package dev.leadlens.collection.internal.osm;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.spi.CampaignRunContext;
import dev.leadlens.collection.spi.CampaignRunContext.Region;
import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.shared.http.PoliteHttpClient;
import dev.leadlens.shared.http.PoliteHttpProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** WireMock against a recorded Overpass response (docs/13 S1-04). No Docker, no network. */
class OverpassConnectorTest {

    private WireMockServer server;
    private OverpassConnector connector;

    @BeforeEach
    void startServer() throws IOException {
        server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
        // What overpass-api.de really serves. The connector gets through because the host is an API host (ADR-0014),
        // not because the fixture agrees with us.
        server.stubFor(get(urlEqualTo("/robots.txt"))
                .willReturn(aResponse().withStatus(200).withBody("User-agent: *\nDisallow: /api/\n")));

        PoliteHttpProperties properties = new PoliteHttpProperties(
                "crawler@leadlens.test",
                "LeadLensBot/1.0 (+mailto:{contact})",
                Duration.ZERO,
                Map.of(),
                3,
                Duration.ofSeconds(60),
                Duration.ofSeconds(30),
                Duration.ofHours(24),
                Duration.ofSeconds(10),
                Duration.ofSeconds(30),
                Set.of("localhost"));
        PoliteHttpClient http = new PoliteHttpClient(properties, new SimpleMeterRegistry());
        OsmTagCatalog catalog = new OsmTagCatalog();
        connector = new OverpassConnector(
                http,
                new OverpassQueryBuilder(catalog),
                new OverpassProperties("http://localhost:" + server.port() + "/api/interpreter", 50_000));
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    @Test
    void fetch_recordedResponse_returnsOneDraftPerNamedElement() throws IOException {
        stubOverpass(fixture());

        List<RawDocumentDraft> drafts = fetchAll();

        // the fixture has four elements; the unnamed warehouse cannot become an organization
        assertThat(drafts).hasSize(3);
        assertThat(drafts).allSatisfy(draft -> {
            assertThat(draft.source()).isEqualTo(SourceType.OSM);
            assertThat(draft.contentType()).isEqualTo("application/json");
        });
        assertThat(drafts.stream().map(RawDocumentDraft::externalId))
                .containsExactly("node/1234567890", "way/234567891", "relation/456789123");
    }

    @Test
    void fetch_recordedResponse_keepsTheWholeElementAsContent() throws IOException {
        stubOverpass(fixture());

        RawDocumentDraft first = fetchAll().getFirst();

        assertThat(first.content())
                .contains("Rheinlager Krefeld GmbH")
                .contains("\"addr:postcode\":\"47809\"")
                .contains("rheinlager-krefeld-gmbh.de");
    }

    @Test
    void fetch_anyQuery_isPostedFormEncodedWithTheIdentifyingUserAgent() throws IOException {
        stubOverpass(fixture());

        fetchAll();

        server.verify(postRequestedFor(urlEqualTo("/api/interpreter"))
                .withHeader("User-Agent", containing("LeadLensBot"))
                .withHeader("Content-Type", containing("application/x-www-form-urlencoded"))
                .withRequestBody(containing("data=")));
    }

    @Test
    void fetch_overpassRefuses_failsTheRunInsteadOfStoringNothingSilently() {
        server.stubFor(
                post(urlEqualTo("/api/interpreter")).willReturn(aResponse().withStatus(400)));

        assertThatThrownBy(this::fetchAll).isInstanceOf(OverpassException.class).hasMessageContaining("400");
    }

    @Test
    void fetch_emptyResult_returnsNoDrafts() {
        stubOverpass("{\"version\":0.6,\"elements\":[]}");

        assertThat(fetchAll()).isEmpty();
    }

    // --- helpers ---------------------------------------------------------------

    private List<RawDocumentDraft> fetchAll() {
        CampaignRunContext context = new CampaignRunContext(
                UUID.randomUUID(),
                Region.adminArea("DE-NW"),
                List.of("building=warehouse", "industrial=warehouse", "office=logistics"),
                List.of("Logistik"));
        try (Stream<RawDocumentDraft> drafts = connector.fetch(context)) {
            return drafts.toList();
        }
    }

    private void stubOverpass(String body) {
        server.stubFor(post(urlEqualTo("/api/interpreter"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(body)));
    }

    private static String fixture() throws IOException {
        return new String(
                new ClassPathResource("fixtures/overpass/warehouse-nrw.json")
                        .getInputStream()
                        .readAllBytes(),
                StandardCharsets.UTF_8);
    }
}
