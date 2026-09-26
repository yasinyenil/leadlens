package dev.leadlens.collection.internal;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.spi.CampaignRunContext;
import dev.leadlens.collection.spi.CampaignRunContext.Region;
import dev.leadlens.shared.Uuids;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * S1-04 end to end: Overpass (WireMock) through the connector into {@code raw_document}, including the hash check that
 * keeps a nightly re-run from storing the same element twice.
 */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class OverpassCollectionIT {

    private static final WireMockServer OVERPASS =
            new WireMockServer(WireMockConfiguration.options().dynamicPort());

    @DynamicPropertySource
    static void overpassEndpoint(DynamicPropertyRegistry registry) {
        if (!OVERPASS.isRunning()) {
            OVERPASS.start();
        }
        registry.add("leadlens.overpass.endpoint", () -> "http://localhost:" + OVERPASS.port() + "/api/interpreter");
        registry.add("leadlens.http.contact-email", () -> "crawler@leadlens.test");
        registry.add("leadlens.http.default-delay", () -> "0s"); // no need to wait 5 s between fixture calls
        registry.add("leadlens.http.max-retries", () -> "0"); // the failure test should not back off for 14 s
        registry.add("leadlens.http.api-hosts", () -> "localhost");
    }

    private final CollectionService collection;
    private final JdbcTemplate jdbc;
    private UUID campaignId;

    OverpassCollectionIT(CollectionService collection, JdbcTemplate jdbc) {
        this.collection = collection;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void stubOverpassAndCreateCampaign() throws IOException {
        OVERPASS.resetAll();
        // what overpass-api.de really serves; the connector gets through because the host is an API host (ADR-0014)
        OVERPASS.stubFor(get(urlEqualTo("/robots.txt"))
                .willReturn(aResponse().withStatus(200).withBody("User-agent: *\nDisallow: /api/\n")));
        stubOverpass(fixture());

        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaignId);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from raw_document");
        jdbc.update("delete from source_run");
        jdbc.update("delete from campaign");
    }

    @Test
    void collect_firstRun_storesOneRawDocumentPerNamedElement() {
        CollectionService.CollectionResult result = collect();

        assertThat(result.fetched()).isEqualTo(3);
        assertThat(result.stored()).isEqualTo(3);
        assertThat(jdbc.queryForList("select external_id from raw_document order by external_id", String.class))
                .containsExactly("node/1234567890", "relation/456789123", "way/234567891");
    }

    @Test
    void collect_firstRun_recordsASucceededSourceRunWithStats() {
        collect();

        Map<String, Object> run = jdbc.queryForMap("select status, stats::text as stats from source_run");
        assertThat(run).containsEntry("status", "SUCCEEDED");
        assertThat(run.get("stats").toString()).contains("\"fetched\": 3").contains("\"new\": 3");
    }

    @Test
    void collect_secondRunWithUnchangedData_storesNothingNew() {
        collect();

        CollectionService.CollectionResult second = collect();

        assertThat(second.fetched()).isEqualTo(3);
        assertThat(second.stored()).isZero();
        assertThat(second.unchanged()).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from raw_document", Integer.class))
                .as("a nightly re-run must not duplicate unchanged elements")
                .isEqualTo(3);
    }

    @Test
    void collect_elementChangedAtTheSource_isStoredAsANewVersion() throws IOException {
        collect();
        stubOverpass(fixture().replace("Rheinlager Krefeld GmbH", "Rheinlager Krefeld GmbH & Co. KG"));

        CollectionService.CollectionResult second = collect();

        assertThat(second.stored()).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                        "select count(*) from raw_document where external_id = 'node/1234567890'", Integer.class))
                .as("provenance keeps the old version too")
                .isEqualTo(2);
    }

    @Test
    void collect_storedDocuments_arePendingForTheExtractionPipeline() {
        collect();

        assertThat(jdbc.queryForList("select distinct processing_status from raw_document", String.class))
                .containsExactly("PENDING");
    }

    @Test
    void collect_overpassFails_marksTheRunFailed() {
        OVERPASS.stubFor(
                post(urlEqualTo("/api/interpreter")).willReturn(aResponse().withStatus(504)));

        CollectionService.CollectionResult result = collect();

        assertThat(result.status()).isEqualTo(CollectionService.CollectionStatus.FAILED);
        assertThat(result.error()).contains("504");
        assertThat(jdbc.queryForObject("select status from source_run", String.class))
                .as("the failure must survive: other sources keep running (docs/08)")
                .isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select error from source_run", String.class))
                .contains("504");
    }

    // --- helpers ---------------------------------------------------------------

    private CollectionService.CollectionResult collect() {
        return collection.collect(
                SourceType.OSM,
                new CampaignRunContext(
                        campaignId,
                        Region.adminArea("DE-NW"),
                        List.of("building=warehouse", "industrial=warehouse", "office=logistics"),
                        List.of()));
    }

    private static void stubOverpass(String body) {
        OVERPASS.stubFor(post(urlEqualTo("/api/interpreter"))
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
