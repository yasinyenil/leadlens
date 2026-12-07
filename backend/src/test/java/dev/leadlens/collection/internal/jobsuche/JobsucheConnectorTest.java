package dev.leadlens.collection.internal.jobsuche;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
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
import dev.leadlens.shared.geo.Geocoder;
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

/** WireMock against fixtures in the shape of the BA Jobsuche API v6 (docs/08 §3). No Docker, no network. */
class JobsucheConnectorTest {

    private static final String PATH = "/jobboerse/jobsuche-service/pc/v6/jobs";
    private static final java.util.concurrent.atomic.AtomicInteger NEXT_REFNR =
            new java.util.concurrent.atomic.AtomicInteger();

    /** Krefeld's centre has a name; the North Sea has none. */
    private static final Geocoder FAKE_GEOCODER = new Geocoder() {
        @Override
        public java.util.Optional<Point> locate(Address address) {
            return java.util.Optional.empty();
        }

        @Override
        public java.util.Optional<String> placeName(double latitude, double longitude) {
            return latitude < 52 ? java.util.Optional.of("Krefeld") : java.util.Optional.empty();
        }
    };

    private WireMockServer server;
    private JobsucheConnector connector;

    @BeforeEach
    void startServer() {
        server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
        connector = connector(5);
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    @Test
    void fetch_onePage_returnsOneDraftPerPostingWithAnEmployer() throws IOException {
        stubTerm("Lager", 1, fixture("lager-nrw-page1.json"));

        List<RawDocumentDraft> drafts = fetch(List.of("Lager"));

        // the third posting has no employer and cannot become an organization
        assertThat(drafts)
                .extracting(RawDocumentDraft::externalId)
                .containsExactly("10001-1000123456-S", "10001-1000234567-S");
        assertThat(drafts).allSatisfy(draft -> {
            assertThat(draft.source()).isEqualTo(SourceType.JOBSUCHE);
            assertThat(draft.contentType()).isEqualTo("application/json");
        });
        assertThat(drafts.getFirst().content())
                .contains("Rheinlager Krefeld GmbH")
                .contains("Fachkraft");
    }

    @Test
    void fetch_postingFromAnExcludedEmployer_isLeftOut() throws IOException {
        stubTerm("Lager", 1, fixture("lager-nrw-page1.json"));

        List<RawDocumentDraft> drafts = connector
                .fetch(new CampaignRunContext(
                        UUID.randomUUID(),
                        Region.adminArea("DE-NW"),
                        List.of(),
                        List.of("Lager"),
                        List.of("Logistikzentrum")))
                .toList();

        // the API has no "not" parameter, so the campaign's NEGATIVE terms are applied to what comes back
        assertThat(drafts).extracting(RawDocumentDraft::externalId).containsExactly("10001-1000123456-S");
    }

    @Test
    void fetch_postingWithAnExcludedTitle_isLeftOut() throws IOException {
        stubTerm("Lager", 1, fixture("lager-nrw-page1.json"));

        List<RawDocumentDraft> drafts = connector
                .fetch(new CampaignRunContext(
                        UUID.randomUUID(),
                        Region.adminArea("DE-NW"),
                        List.of(),
                        List.of("Lager"),
                        List.of("fachkraft")))
                .toList();

        assertThat(drafts).extracting(RawDocumentDraft::externalId).containsExactly("10001-1000234567-S");
    }

    @Test
    void fetch_request_carriesTheDocumentedParametersAndKey() throws IOException {
        stubTerm("Lager", 1, fixture("lager-nrw-page1.json"));

        fetch(List.of("Lager"));

        server.verify(getRequestedFor(urlPathEqualTo(PATH))
                .withQueryParam("was", equalTo("Lager"))
                .withQueryParam("wo", equalTo("Nordrhein-Westfalen"))
                .withQueryParam("angebotsart", equalTo("1"))
                .withQueryParam("veroeffentlichtseit", equalTo("30"))
                .withQueryParam("size", equalTo("100"))
                .withHeader("X-API-Key", equalTo("jobboerse-jobsuche")));
    }

    @Test
    void fetch_samePostingFoundByTwoTerms_isReturnedOnce() throws IOException {
        stubTerm("Lager", 1, fixture("lager-nrw-page1.json"));
        stubTerm("Logistik", 1, fixture("logistik-nrw-page1.json"));

        List<RawDocumentDraft> drafts = fetch(List.of("Lager", "Logistik"));

        assertThat(drafts)
                .extracting(RawDocumentDraft::externalId)
                .containsExactly("10001-1000123456-S", "10001-1000234567-S", "10001-1000456789-S");
    }

    @Test
    void fetch_morePagesThanAllowed_stopsAtTheLimit() {
        connector = connector(2);
        String fullPage = page(100, 1_000);
        stubTerm("Lager", 1, fullPage);
        stubTerm("Lager", 2, fullPage);
        stubTerm("Lager", 3, fullPage);

        fetch(List.of("Lager"));

        server.verify(2, getRequestedFor(urlPathEqualTo(PATH)));
    }

    @Test
    void fetch_lastPageShorterThanAPage_doesNotAskForTheNext() {
        stubTerm("Lager", 1, page(100, 130));
        stubTerm("Lager", 2, page(30, 130));

        List<RawDocumentDraft> drafts = fetch(List.of("Lager"));

        assertThat(drafts).hasSize(130);
        server.verify(2, getRequestedFor(urlPathEqualTo(PATH)));
    }

    @Test
    void fetch_noResults_isEmptyNotAnError() {
        server.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse().withStatus(404)));

        assertThat(fetch(List.of("Lagerfeuerholz"))).isEmpty();
    }

    @Test
    void fetch_serverError_failsTheSource() {
        server.stubFor(get(urlPathEqualTo(PATH)).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> fetch(List.of("Lager")))
                .isInstanceOf(JobsucheException.class)
                .hasMessageContaining("500");
    }

    @Test
    void fetch_radiusCampaign_searchesAroundThePlaceAtItsCentre() throws IOException {
        server.stubFor(get(urlPathEqualTo(PATH))
                .withQueryParam("wo", equalTo("Krefeld"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(fixture("lager-nrw-page1.json"))));
        CampaignRunContext context =
                new CampaignRunContext(UUID.randomUUID(), Region.radius(51.33, 6.56, 25), List.of(), List.of("Lager"));

        List<RawDocumentDraft> drafts = connector.fetch(context).toList();

        assertThat(drafts).hasSize(2);
        server.verify(getRequestedFor(urlPathEqualTo(PATH))
                .withQueryParam("wo", equalTo("Krefeld"))
                .withQueryParam("umkreis", equalTo("25")));
    }

    @Test
    void fetch_radiusCampaignWithoutAPlaceAtItsCentre_saysWhy() {
        CampaignRunContext context =
                new CampaignRunContext(UUID.randomUUID(), Region.radius(54.5, 7.0, 25), List.of(), List.of("Lager"));

        assertThatThrownBy(() -> connector.fetch(context).toList())
                .isInstanceOf(JobsucheException.class)
                .hasMessageContaining("no place is known");
        server.verify(0, getRequestedFor(urlPathEqualTo(PATH)));
    }

    @Test
    void fetch_adminAreaCampaign_sendsNoRadius() throws IOException {
        stubTerm("Lager", 1, fixture("lager-nrw-page1.json"));

        fetch(List.of("Lager"));

        server.verify(getRequestedFor(urlPathEqualTo(PATH)).withoutQueryParam("umkreis"));
    }

    @Test
    void fetch_noSearchTerm_isRefused() {
        assertThatThrownBy(() -> fetch(List.of())).isInstanceOf(JobsucheException.class);
    }

    // --- helpers ---------------------------------------------------------------

    private JobsucheConnector connector(int maxPages) {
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
        return new JobsucheConnector(
                new PoliteHttpClient(http, new SimpleMeterRegistry(), AddressGuard.unrestrictedForTests()),
                new JobsucheProperties(
                        "http://localhost:" + server.port() + PATH, "jobboerse-jobsuche", 100, maxPages, 10, 30),
                FAKE_GEOCODER);
    }

    private List<RawDocumentDraft> fetch(List<String> terms) {
        return connector
                .fetch(new CampaignRunContext(UUID.randomUUID(), Region.adminArea("DE-NW"), List.of(), terms))
                .toList();
    }

    private void stubTerm(String term, int page, String body) {
        server.stubFor(get(urlPathEqualTo(PATH))
                .withQueryParam("was", equalTo(term))
                .withQueryParam("page", equalTo(String.valueOf(page)))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody(body)));
    }

    /** A synthetic page of {@code count} postings with unique refnrs, out of {@code total}. */
    private static String page(int count, int total) {
        StringBuilder postings = new StringBuilder();
        int offset = NEXT_REFNR.getAndAdd(count); // unique across pages, so no posting is deduplicated away
        for (int i = 0; i < count; i++) {
            postings.append(i == 0 ? "" : ",")
                    .append("{\"referenznummer\":\"R-")
                    .append(offset + i)
                    .append("\",\"stellenangebotsTitel\":\"Lagerhelfer\",\"firma\":\"Firma ")
                    .append(offset + i)
                    .append(" GmbH\"}");
        }
        return "{\"ergebnisliste\":[" + postings + "],\"maxErgebnisse\":" + total + "}";
    }

    private static String fixture(String name) throws IOException {
        return new ClassPathResource("fixtures/jobsuche/" + name).getContentAsString(StandardCharsets.UTF_8);
    }
}
