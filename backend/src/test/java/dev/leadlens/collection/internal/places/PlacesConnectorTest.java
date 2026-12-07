package dev.leadlens.collection.internal.places;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.WebsiteCrawls;
import dev.leadlens.collection.spi.CampaignRunContext;
import dev.leadlens.collection.spi.CampaignRunContext.Region;
import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.shared.http.AddressGuard;
import dev.leadlens.shared.http.PoliteHttpClient;
import dev.leadlens.shared.http.PoliteHttpProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** WireMock in the shape of Places API (New) Text Search. No key of ours, no network, no cost. */
class PlacesConnectorTest {

    private static final String PATH = "/v1/places:searchText";
    private static final UUID CAMPAIGN = UUID.fromString("0199a000-0000-7000-8000-00000000c001");

    private WireMockServer server;
    private final List<String> crawled = new ArrayList<>();

    @BeforeEach
    void startServer() {
        server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    @Test
    void fetch_results_storesOnlyThePlaceIdAndCrawlsTheWebsite() {
        server.stubFor(post(urlPathEqualTo(PATH)).willReturn(json("""
                        {"places": [
                          {"id": "ChIJ-rheinlager", "websiteUri": "https://www.rheinlager.de/"},
                          {"id": "ChIJ-no-website"}
                        ]}
                        """)));

        List<RawDocumentDraft> drafts =
                connector("secret-key", 30).fetch(adminArea("Logistik")).toList();

        assertThat(drafts)
                .extracting(RawDocumentDraft::externalId)
                .containsExactly("ChIJ-rheinlager", "ChIJ-no-website");
        assertThat(drafts.getFirst().source()).isEqualTo(SourceType.PLACES);
        assertThat(drafts.getFirst().content()).isEqualTo("{\"placeId\":\"ChIJ-rheinlager\"}");
        assertThat(drafts.getFirst().url()).isNull();
        assertThat(crawled).containsExactly(CAMPAIGN + " https://www.rheinlager.de/");
        server.verify(postRequestedFor(urlPathEqualTo(PATH))
                .withHeader("X-Goog-Api-Key", equalTo("secret-key"))
                .withHeader("X-Goog-FieldMask", equalTo("places.id,places.websiteUri,nextPageToken"))
                .withRequestBody(
                        equalToJson("{\"textQuery\": \"Logistik in Nordrhein-Westfalen\", \"languageCode\": \"de\","
                                + " \"regionCode\": \"DE\", \"pageSize\": 20}")));
    }

    @Test
    void fetch_nextPageToken_followsItAndStopsAtTheLastPage() {
        server.stubFor(post(urlPathEqualTo(PATH))
                .withRequestBody(matchingJsonPath("$[?(!@.pageToken)]"))
                .willReturn(json("{\"places\": [{\"id\": \"p1\"}], \"nextPageToken\": \"t2\"}")));
        server.stubFor(post(urlPathEqualTo(PATH))
                .withRequestBody(matchingJsonPath("$.pageToken", equalTo("t2")))
                .willReturn(json("{\"places\": [{\"id\": \"p2\"}, {\"id\": \"p1\"}]}")));

        List<RawDocumentDraft> drafts =
                connector("key", 30).fetch(adminArea("Lager")).toList();

        assertThat(drafts).extracting(RawDocumentDraft::externalId).containsExactly("p1", "p2");
        server.verify(2, postRequestedFor(urlPathEqualTo(PATH)));
    }

    @Test
    void fetch_budget_stopsAfterMaxRequestsAcrossTerms() {
        server.stubFor(post(urlPathEqualTo(PATH))
                .willReturn(json("{\"places\": [{\"id\": \"p\"}], \"nextPageToken\": \"more\"}")));

        connector("key", 2).fetch(adminArea("Lager", "Logistik")).toList();

        server.verify(2, postRequestedFor(urlPathEqualTo(PATH)));
    }

    @Test
    void fetch_radius_biasesAroundTheCentreCappedAtFiftyKilometres() {
        server.stubFor(post(urlPathEqualTo(PATH)).willReturn(json("{}")));

        connector("key", 30)
                .fetch(new CampaignRunContext(
                        CAMPAIGN, Region.radius(51.3401, 6.5912, 80), List.of(), List.of("Lager")))
                .toList();

        server.verify(postRequestedFor(urlPathEqualTo(PATH))
                .withRequestBody(matchingJsonPath("$.textQuery", equalTo("Lager")))
                .withRequestBody(matchingJsonPath("$.locationBias.circle.radius", equalTo("50000")))
                .withRequestBody(matchingJsonPath("$.locationBias.circle.center.latitude", equalTo("51.3401"))));
    }

    @Test
    void fetch_noKey_failsWithoutCallingGoogle() {
        assertThatThrownBy(() -> connector("", 30).fetch(adminArea("Lager")))
                .isInstanceOf(PlacesException.class)
                .hasMessageContaining("GOOGLE_PLACES_API_KEY");
        assertThat(server.getAllServeEvents()).isEmpty();
    }

    @Test
    void fetch_apiError_failsTheSourceWithoutEchoingTheKey() {
        server.stubFor(post(urlPathEqualTo(PATH))
                .willReturn(aResponse().withStatus(403).withBody("API key secret-key is not valid")));

        assertThatThrownBy(() -> connector("secret-key", 30).fetch(adminArea("Lager")))
                .isInstanceOf(PlacesException.class)
                .hasMessage("Google Places answered 403");
    }

    @Test
    void fetch_noTerm_isRefused() {
        assertThatThrownBy(() -> connector("key", 30).fetch(adminArea()))
                .isInstanceOf(PlacesException.class)
                .hasMessageContaining("search term");
    }

    private PlacesConnector connector(String key, int maxRequests) {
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
        WebsiteCrawls crawls = (organizationId, campaignId, websiteUrl) -> crawled.add(campaignId + " " + websiteUrl);
        return new PlacesConnector(
                new PoliteHttpClient(http, new SimpleMeterRegistry(), AddressGuard.unrestrictedForTests()),
                new PlacesProperties(key, "http://localhost:" + server.port() + PATH, maxRequests, 3, 10),
                crawls);
    }

    private static CampaignRunContext adminArea(String... terms) {
        return new CampaignRunContext(CAMPAIGN, Region.adminArea("DE-NW"), List.of(), List.of(terms));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder json(String body) {
        return aResponse().withHeader("Content-Type", "application/json").withBody(body);
    }
}
