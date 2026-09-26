package dev.leadlens.organization.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.shared.Uuids;
import java.time.Duration;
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
import org.springframework.transaction.support.TransactionTemplate;

/**
 * S2-04 end to end with the fake embedding model: stale organizations are embedded, unchanged ones are not embedded
 * again, and similarity search runs on the HNSW index.
 *
 * <p>The fake gives the same vector for the same text and unrelated vectors otherwise, so "similar" here means
 * "identical text"; what nomic-embed-text finds similar is a question for real data, not for this test.
 */
@Tag("integration")
@SpringBootTest(properties = "leadlens.search.min-similarity=0.99")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class EmbeddingIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private final EmbeddingService embeddings;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final JdbcTemplate jdbc;
    private final MockMvcTester mvc;
    private UUID campaignId;

    EmbeddingIT(
            EmbeddingService embeddings,
            ApplicationEventPublisher events,
            TransactionTemplate transactions,
            JdbcTemplate jdbc,
            MockMvcTester mvc) {
        this.embeddings = embeddings;
        this.events = events;
        this.transactions = transactions;
        this.jdbc = jdbc;
        this.mvc = mvc;
    }

    @BeforeEach
    void createCampaign() {
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaignId);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {
            "lead",
            "field_provenance",
            "contact_point",
            "location",
            "organization_alias",
            "organization",
            "raw_document",
            "llm_call",
            "campaign"
        }) {
            jdbc.update("delete from " + table);
        }
    }

    @Test
    void embedStale_newOrganization_getsAVectorAndIsNoLongerStale() {
        sight(1, "Rheinlager Krefeld GmbH", 51.34, 6.59);

        assertThat(embeddings.embedStale(50)).isEqualTo(1);

        assertThat(jdbc.queryForObject(
                        "select embedding is not null and not embedding_stale and embedding_hash is not null "
                                + "from organization",
                        Boolean.class))
                .isTrue();
        assertThat(embedCalls()).isEqualTo(1);
    }

    @Test
    void embedStale_unchangedText_doesNotCallTheModelAgain() {
        sight(1, "Rheinlager Krefeld GmbH", 51.34, 6.59);
        embeddings.embedStale(50);
        jdbc.update("update organization set embedding_stale = true");

        embeddings.embedStale(50);

        assertThat(embedCalls()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select embedding_stale from organization", Boolean.class))
                .isFalse();
    }

    @Test
    void embedStale_changedDescription_embedsAgain() {
        sight(1, "Rheinlager Krefeld GmbH", 51.34, 6.59);
        embeddings.embedStale(50);
        String before = jdbc.queryForObject("select embedding::text from organization", String.class);

        jdbc.update("update organization set description = 'Kontraktlogistik', embedding_stale = true");
        embeddings.embedStale(50);

        assertThat(embedCalls()).isEqualTo(2);
        assertThat(jdbc.queryForObject("select embedding::text from organization", String.class))
                .isNotEqualTo(before);
    }

    @Test
    void similar_sameTextElsewhere_comesFirstAndItselfIsExcluded() {
        // the same company name 60 km apart: two organizations (rule 4 needs 200 m), and identical embedded text
        UUID krefeld = sight(1, "Rheinlager GmbH", 51.34, 6.59);
        UUID koeln = sight(2, "Rheinlager GmbH", 50.94, 6.96);
        sight(3, "Bäckerei Schmitz", 50.93, 6.95);
        embeddings.embedStale(50);

        assertThat(mvc.get().uri("/api/v1/organizations/" + krefeld + "/similar"))
                .hasStatusOk()
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$[0].organizationId").isEqualTo(koeln.toString());
                    assertThat(json)
                            .extractingPath("$[0].similarity")
                            .asNumber()
                            .satisfies(similarity ->
                                    assertThat(similarity.doubleValue()).isGreaterThan(0.999));
                    assertThat(json)
                            .extractingPath("$[*].organizationId")
                            .asArray()
                            .doesNotContain(krefeld.toString());
                });
    }

    @Test
    void similar_notEmbeddedYet_isEmpty() {
        UUID krefeld = sight(1, "Rheinlager GmbH", 51.34, 6.59);

        assertThat(mvc.get().uri("/api/v1/organizations/" + krefeld + "/similar"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$")
                .asArray()
                .isEmpty();
    }

    @Test
    void leads_similarTo_keepsOnlyTheSimilarOnes() {
        UUID krefeld = sight(1, "Rheinlager GmbH", 51.34, 6.59);
        sight(2, "Rheinlager GmbH", 50.94, 6.96);
        sight(3, "Bäckerei Schmitz", 50.93, 6.95);
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("lead")).isEqualTo(3));
        embeddings.embedStale(50);
        // with the fake model the bakery is dissimilar; keep only neighbours that are (nearly) identical
        jdbc.update("update organization set embedding = null where name like 'Bäckerei%'");

        assertThat(mvc.get().uri("/api/v1/campaigns/" + campaignId + "/leads?similarTo=" + krefeld))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.items[*].name")
                .asArray()
                .containsExactly("Rheinlager GmbH");
    }

    @Test
    void leads_textWithoutFullTextHit_stillWorksAndFindsNothingDissimilar() {
        sight(1, "Rheinlager GmbH", 51.34, 6.59);
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("lead")).isEqualTo(1));
        embeddings.embedStale(50);

        // the query is embedded (one more call) and compared; with a 0.99 threshold nothing unrelated gets in
        assertThat(mvc.get().uri("/api/v1/campaigns/" + campaignId + "/leads?q=Tiefkühllogistik"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.items")
                .asArray()
                .isEmpty();
        assertThat(embedCalls()).isEqualTo(2);
    }

    // --- helpers ---------------------------------------------------------------

    private UUID sight(int osmId, String name, double lat, double lon) {
        String element = "{\"type\":\"node\",\"id\":" + osmId + ",\"lat\":" + lat + ",\"lon\":" + lon
                + ",\"tags\":{\"name\":\"" + name + "\"}}";
        UUID documentId = transactions.execute(status -> {
            UUID id = Uuids.v7();
            jdbc.update("""
                    insert into raw_document (id, source, external_id, content_type, content, content_hash, fetched_at)
                    values (?, 'OSM', ?, 'application/json', ?, md5(?), now())
                    """, id, "node/" + osmId, element, element);
            events.publishEvent(new RawDocumentStored(id, campaignId, SourceType.OSM, "node/" + osmId));
            return id;
        });
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(jdbc.queryForObject(
                                "select count(*) from field_provenance where raw_document_id = ?",
                                Integer.class,
                                documentId))
                        .isPositive());
        return jdbc.queryForObject(
                "select entity_id from field_provenance where raw_document_id = ? limit 1", UUID.class, documentId);
    }

    private Integer embedCalls() {
        return jdbc.queryForObject("select count(*) from llm_call where purpose = 'embed'", Integer.class);
    }

    private Integer count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
