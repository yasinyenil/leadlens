package dev.leadlens.collection.internal.wikidata;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.spi.CampaignRunContext;
import dev.leadlens.collection.spi.CampaignRunContext.Region;
import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.shared.http.AddressGuard;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/** WireMock against a fixture in the shape of the Wikidata Query Service's JSON results. No network. */
class WikidataConnectorTest {

    private static final String PATH = "/sparql";

    private WireMockServer server;
    private WikidataConnector connector;

    @BeforeEach
    void startServer() {
        server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
        PoliteHttpProperties http = new PoliteHttpProperties(
                "crawler@leadlens.test",
                "LeadLensBot/1.0 (+mailto:{contact})",
                Duration.ZERO,
                Map.of(),
                0,
                Duration.ofSeconds(60),
                Duration.ofSeconds(30),
                Duration.ofHours(24),
                Duration.ofSeconds(10),
                Duration.ofSeconds(10),
                Map.of(),
                Set.of("localhost")); // a documented API, like the real host (ADR-0014)
        connector = new WikidataConnector(
                new PoliteHttpClient(http, new SimpleMeterRegistry(), AddressGuard.unrestrictedForTests()),
                new WikidataProperties("http://localhost:" + server.port() + PATH, 500, 10));
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    @Test
    void fetch_results_returnsOneDraftPerCompanyKeyedByItemId() throws IOException {
        server.stubFor(get(urlPathEqualTo(PATH))
                .withQueryParam("query", containing("\"DE-NW\""))
                .willReturn(aResponse()
                        .withHeader("Content-Type", "application/sparql-results+json")
                        .withBody(fixture())));

        List<RawDocumentDraft> drafts = fetch(List.of("Logistik"));

        // the third row is a blank node, not an item
        assertThat(drafts).extracting(RawDocumentDraft::externalId).containsExactly("Q100001", "Q100002");
        assertThat(drafts.getFirst().source()).isEqualTo(SourceType.WIKIDATA);
        assertThat(drafts.getFirst().url()).isEqualTo("https://www.wikidata.org/wiki/Q100001");
        assertThat(drafts.getFirst().content()).contains("Rheinlager Logistik");
        server.verify(getRequestedFor(urlPathEqualTo(PATH))
                .withHeader("Accept", equalTo("application/sparql-results+json"))
                .withHeader("User-Agent", containing("crawler@leadlens.test")));
    }

    @Test
    void fetch_serviceError_failsTheSource() {
        server.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse().withStatus(400)));

        assertThatThrownBy(() -> fetch(List.of("Logistik")))
                .isInstanceOf(WikidataException.class)
                .hasMessageContaining("400");
    }

    @Test
    void fetch_noTerm_isRefusedWithoutAQuery() {
        assertThatThrownBy(() -> fetch(List.of())).isInstanceOf(WikidataException.class);
        assertThat(server.getAllServeEvents()).isEmpty();
    }

    private List<RawDocumentDraft> fetch(List<String> terms) {
        return connector
                .fetch(new CampaignRunContext(UUID.randomUUID(), Region.adminArea("DE-NW"), List.of(), terms))
                .toList();
    }

    private static String fixture() throws IOException {
        return new ClassPathResource("wikidata/logistik-nrw.json").getContentAsString(StandardCharsets.UTF_8);
    }
}
