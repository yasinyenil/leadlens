package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.extraction.internal.llm.fake.FakeChatModel;
import dev.leadlens.lead.internal.RescoringJob;
import dev.leadlens.shared.Uuids;
import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * S2-06: sightings run through the real pipeline and come out as scored leads, and the score follows what happens
 * afterwards: a classification, a job posting, time passing, a campaign's weights. The campaign's region is a 10 km
 * circle around Krefeld.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser
class ScoringIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final double KREFELD_LAT = 51.3388;
    private static final double KREFELD_LON = 6.5853;

    private final MockMvcTester mvc;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final JdbcTemplate jdbc;
    private final FakeChatModel chatModel;
    private final RescoringJob rescoring;
    private UUID campaignId;

    ScoringIT(
            MockMvcTester mvc,
            ApplicationEventPublisher events,
            TransactionTemplate transactions,
            JdbcTemplate jdbc,
            FakeChatModel chatModel,
            RescoringJob rescoring) {
        this.mvc = mvc;
        this.events = events;
        this.transactions = transactions;
        this.jdbc = jdbc;
        this.chatModel = chatModel;
        this.rescoring = rescoring;
    }

    @BeforeEach
    void createCampaign() {
        chatModel.reset();
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_center, region_radius_km, region_polygon, sources)
                values (?, 'Warehouse Krefeld', 'RADIUS', st_point(?, ?, 4326)::geography, 10,
                        st_multi(st_buffer(st_point(?, ?, 4326)::geography, 10000)::geometry)::geography,
                        string_to_array('OSM,JOBSUCHE', ','))
                """, campaignId, KREFELD_LON, KREFELD_LAT, KREFELD_LON, KREFELD_LAT);
        jdbc.update(
                "insert into taxonomy_category (id, campaign_id, code, label, description) values (?, ?, ?, ?, ?)",
                Uuids.v7(),
                campaignId,
                "CONTRACT_LOGISTICS",
                "Kontraktlogistik",
                "Lagert und kommissioniert für Kunden.");
    }

    @AfterEach
    void cleanUp() {
        chatModel.reset();
        for (String table : new String[] {
            "merge_candidate",
            "organization_classification",
            "organization_category",
            "lead",
            "signal",
            "field_provenance",
            "contact_point",
            "location",
            "person",
            "organization_alias",
            "organization",
            "raw_document",
            "llm_call",
            "taxonomy_category",
            "campaign"
        }) {
            jdbc.update("delete from " + table);
        }
    }

    @Test
    void sighting_insideTheRegion_isScoredAndExplained() {
        classifyAs(0.8);

        sighting(SourceType.OSM, "node/1", osm(1, KREFELD_LAT, KREFELD_LON, "+49 2151 555123"));

        // 0.8 × 30 category + 15 region + 5 unknown size + 5 phone
        await().atMost(TIMEOUT).until(() -> score() == 49);
        MvcTestResult leads =
                mvc.get().uri("/api/v1/campaigns/{id}/leads", campaignId).exchange();
        assertThat(leads).bodyJson().extractingPath("$.items[0].score").isEqualTo(49);
        assertThat(leads)
                .bodyJson()
                .extractingPath("$.items[0].scoreBreakdown[*].points")
                .asArray()
                .containsExactly(24, 15, 5, 0, 0, 5);
        assertThat(leads)
                .bodyJson()
                .extractingPath("$.items[0].scoreBreakdown[0].reason")
                .isEqualTo("Kontraktlogistik (80 %)");
        assertThat(mvc.get()
                        .uri("/api/v1/campaigns/{id}/leads?minScore=50", campaignId)
                        .exchange())
                .bodyJson()
                .extractingPath("$.items")
                .asArray()
                .isEmpty();
    }

    @Test
    void jobPosting_addsIntent_andAgesOutInTheNightlyRescoring() {
        classifyAs(0.8);
        classifyAs(0.8); // the posting's title changes what the classifier sees
        sighting(SourceType.OSM, "node/2", osm(2, KREFELD_LAT, KREFELD_LON, "+49 2151 555123"));
        await().atMost(TIMEOUT).until(() -> score() == 49);

        sighting(SourceType.JOBSUCHE, "R-1", posting("R-1", LocalDate.now().minusDays(2)));

        await().atMost(TIMEOUT).until(() -> score() == 64);
        assertThat(jdbc.queryForObject("select count(*) from lead", Integer.class))
                .isOne();

        jdbc.update("update signal set occurred_at = now() - interval '40 days'");
        rescoring.run();

        assertThat(score()).isEqualTo(49);
    }

    @Test
    void campaignWeights_changeTheScoreAtTheNextRescoring() {
        classifyAs(0.8);
        sighting(SourceType.OSM, "node/3", osm(3, KREFELD_LAT, KREFELD_LON, null));
        await().atMost(TIMEOUT).until(() -> score() == 44);

        jdbc.update(
                "update campaign set scoring_weights = '{\"categoryFit\": 60, \"region\": 0}'::jsonb where id = ?",
                campaignId);
        rescoring.run();

        // 0.8 × 60 + 0 + 5
        assertThat(score()).isEqualTo(53);
    }

    @Test
    void sighting_justOutsideTheRegion_getsTheBufferPoints() {
        chatModel.enqueue("""
                {"categories": [], "wzCode": null}
                """);

        // about 20 km north of the centre: 10 km outside the circle, inside the 25 km buffer
        sighting(SourceType.OSM, "node/4", osm(4, KREFELD_LAT + 0.18, KREFELD_LON, null));

        await().atMost(TIMEOUT)
                .until(() ->
                        jdbc.queryForObject("select count(*) from organization_classification", Integer.class) == 1);
        // 0 category + 7 region + 5 size
        await().atMost(TIMEOUT).until(() -> score() == 12);
    }

    // --- helpers ---------------------------------------------------------------

    private void classifyAs(double confidence) {
        chatModel.enqueue("""
                {"categories": [{"code": "CONTRACT_LOGISTICS", "confidence": %s}], "wzCode": "52"}
                """.formatted(confidence));
    }

    private int score() {
        Integer score = jdbc.queryForList("select score from lead", Integer.class).stream()
                .findFirst()
                .orElse(-1);
        return score;
    }

    private void sighting(SourceType source, String externalId, String content) {
        UUID documentId = transactions.execute(status -> {
            UUID id = Uuids.v7();
            jdbc.update("""
                    insert into raw_document (id, source, external_id, content_type, content, content_hash, fetched_at)
                    values (?, ?, ?, 'application/json', ?, md5(?), now())
                    """, id, source.name(), externalId, content, content);
            events.publishEvent(new RawDocumentStored(id, campaignId, source, externalId));
            return id;
        });
        await().atMost(TIMEOUT)
                .until(() -> jdbc.queryForObject(
                                "select count(*) from field_provenance where raw_document_id = ?",
                                Integer.class,
                                documentId)
                        > 0);
    }

    private static String osm(long id, double lat, double lon, String phone) {
        return """
                {"type": "node", "id": %d, "lat": %s, "lon": %s,
                 "tags": {"name": "Rheinlager Krefeld GmbH", "addr:city": "Krefeld"%s}}
                """.formatted(id, lat, lon, phone == null ? "" : ", \"phone\": \"" + phone + "\"");
    }

    private static String posting(String refnr, LocalDate published) {
        return """
                {"refnr": "%s", "titel": "Fachkraft Lagerlogistik (m/w/d)", "arbeitgeber": "Rheinlager Krefeld GmbH",
                 "aktuelleVeroeffentlichungsdatum": "%s",
                 "arbeitsort": {"plz": "47809", "ort": "Krefeld", "koordinaten": {"lat": %s, "lon": %s}}}
                """.formatted(refnr, published, KREFELD_LAT, KREFELD_LON);
    }
}
