package dev.leadlens.organization.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.extraction.internal.llm.fake.FakeChatModel;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * S2-03 end to end: a sighting of an organization in a campaign with a taxonomy is classified by the (fake) model,
 * the result is checked and stored, and what the model could not place lands in the review queue.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class ClassificationIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final JdbcTemplate jdbc;
    private final FakeChatModel chatModel;
    private final MockMvcTester mvc;
    private UUID campaignId;

    ClassificationIT(
            ApplicationEventPublisher events,
            TransactionTemplate transactions,
            JdbcTemplate jdbc,
            FakeChatModel chatModel,
            MockMvcTester mvc) {
        this.events = events;
        this.transactions = transactions;
        this.jdbc = jdbc;
        this.chatModel = chatModel;
        this.mvc = mvc;
    }

    @BeforeEach
    void createCampaignWithTaxonomy() {
        chatModel.reset();
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaignId);
        category("CONTRACT_LOGISTICS", "Kontraktlogistik", "Lagert und kommissioniert für Kunden.");
        category("FORWARDING", "Spedition", "Organisiert Transporte.");
    }

    @AfterEach
    void cleanUp() {
        chatModel.reset();
        for (String table : new String[] {
            "organization_classification",
            "organization_category",
            "lead",
            "signal",
            "field_provenance",
            "contact_point",
            "location",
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
    void sighting_confidentAnswer_isStoredWithCategoryAndWzDivision() {
        chatModel.enqueue("""
                {"categories": [{"code": "CONTRACT_LOGISTICS", "confidence": 0.9}], "wzCode": "52"}
                """);

        sight("node/1", "Rheinlager Krefeld GmbH");

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(status()).isEqualTo("CLASSIFIED"));
        assertThat(jdbc.queryForObject("""
                        select t.code from organization_category oc join taxonomy_category t on t.id = oc.category_id
                        """, String.class)).isEqualTo("CONTRACT_LOGISTICS");
        assertThat(jdbc.queryForObject("select wz_code from organization", String.class))
                .isEqualTo("52");
        assertThat(jdbc.queryForObject("select method from field_provenance where field = 'wz_code'", String.class))
                .isEqualTo("LLM");
        assertThat(chatModel.receivedPrompts().getFirst())
                .contains("Rheinlager Krefeld GmbH")
                .contains("FORWARDING");
    }

    @Test
    void sighting_classifiedCategory_isTheLeadsCategory() {
        chatModel.enqueue("""
                {"categories": [{"code": "FORWARDING", "confidence": 0.8}], "wzCode": "52"}
                """);

        sight("node/1", "Rheinlager Krefeld GmbH");
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(status()).isEqualTo("CLASSIFIED"));
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("lead")).isEqualTo(1));

        assertThat(mvc.get().uri("/api/v1/campaigns/" + campaignId + "/leads"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.items[0].category")
                .isEqualTo("Spedition");
    }

    @Test
    void sighting_lowConfidence_landsInTheReviewQueue() {
        chatModel.enqueue("""
                {"categories": [{"code": "CONTRACT_LOGISTICS", "confidence": 0.3}], "wzCode": null}
                """);

        sight("node/1", "Muster Handels GmbH");

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(status()).isEqualTo("UNCLASSIFIED"));
        assertThat(count("organization_category")).isZero();
        assertThat(mvc.get().uri("/api/v1/review/unclassified?campaignId=" + campaignId))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$[0].name")
                .isEqualTo("Muster Handels GmbH");
    }

    @Test
    void sameSightingAgain_isNotClassifiedAgain() {
        chatModel.enqueue("""
                {"categories": [{"code": "CONTRACT_LOGISTICS", "confidence": 0.9}], "wzCode": "52"}
                """);
        sight("node/1", "Rheinlager Krefeld GmbH");
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(status()).isEqualTo("CLASSIFIED"));

        // a changed OSM element with the same name: the organization is upserted again, the classifier's input is not
        UUID second = sight("node/1", "Rheinlager Krefeld GmbH", "\"addr:city\":\"Krefeld\"");
        awaitProcessed(second);
        await().pollDelay(Duration.ofSeconds(1)).atMost(TIMEOUT).until(() -> true); // let a classification finish

        assertThat(jdbc.queryForObject("select count(*) from llm_call where purpose = 'classify'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void manualAssignment_isStoredAndNeverOverwrittenByTheModel() {
        chatModel.enqueue("""
                {"categories": [], "wzCode": null}
                """);
        sight("node/1", "Muster Handels GmbH");
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(status()).isEqualTo("UNCLASSIFIED"));
        UUID organizationId = jdbc.queryForObject("select id from organization", UUID.class);

        assertThat(mvc.put()
                        .uri("/api/v1/organizations/" + organizationId + "/categories")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"campaignId\":\"" + campaignId + "\",\"codes\":[\"FORWARDING\"]}"))
                .hasStatus(204);

        assertThat(status()).isEqualTo("MANUAL");
        assertThat(jdbc.queryForObject("select confidence from organization_category", Float.class))
                .isEqualTo(1.0f);
        assertThat(mvc.get().uri("/api/v1/review/unclassified?campaignId=" + campaignId))
                .bodyJson()
                .extractingPath("$")
                .asArray()
                .isEmpty();

        UUID second = sight("node/1", "Muster Handels GmbH", "\"addr:city\":\"Krefeld\"");
        awaitProcessed(second);
        await().pollDelay(Duration.ofSeconds(1)).atMost(TIMEOUT).until(() -> true);
        assertThat(status()).isEqualTo("MANUAL");
        assertThat(jdbc.queryForObject("select count(*) from llm_call where purpose = 'classify'", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void assign_unknownCategory_is400() {
        chatModel.enqueue("""
                {"categories": [], "wzCode": null}
                """);
        sight("node/1", "Muster Handels GmbH");
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(status()).isEqualTo("UNCLASSIFIED"));
        UUID organizationId = jdbc.queryForObject("select id from organization", UUID.class);

        assertThat(mvc.put()
                        .uri("/api/v1/organizations/" + organizationId + "/categories")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"campaignId\":\"" + campaignId + "\",\"codes\":[\"COLD_STORAGE\"]}"))
                .hasStatus(400);
    }

    @Test
    void campaignWithoutTaxonomy_isNotClassifiedAtAll() {
        jdbc.update("delete from taxonomy_category");

        sight("node/1", "Rheinlager Krefeld GmbH");
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("lead")).isEqualTo(1));

        assertThat(count("organization_classification")).isZero();
        assertThat(jdbc.queryForObject("select count(*) from llm_call where purpose = 'classify'", Integer.class))
                .isZero();
    }

    @Test
    void profile_showsCategoriesAndTheWzDivision() {
        chatModel.enqueue("""
                {"categories": [{"code": "CONTRACT_LOGISTICS", "confidence": 0.9}], "wzCode": "52"}
                """);
        sight("node/1", "Rheinlager Krefeld GmbH");
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(status()).isEqualTo("CLASSIFIED"));
        UUID organizationId = jdbc.queryForObject("select id from organization", UUID.class);

        var profile = assertThat(mvc.get().uri("/api/v1/organizations/" + organizationId))
                .hasStatusOk()
                .bodyJson();
        profile.extractingPath("$.wzCode").isEqualTo("52");
        profile.extractingPath("$.wzLabel").asString().startsWith("Lagerei");
        profile.extractingPath("$.categories[0].label").isEqualTo("Kontraktlogistik");
    }

    // --- helpers ---------------------------------------------------------------

    private void category(String code, String label, String description) {
        jdbc.update(
                "insert into taxonomy_category (id, campaign_id, code, label, description) values (?, ?, ?, ?, ?)",
                Uuids.v7(),
                campaignId,
                code,
                label,
                description);
    }

    private UUID sight(String osmId, String name, String... extraTags) {
        String tags = "\"name\":\"" + name + "\"" + (extraTags.length == 0 ? "" : "," + String.join(",", extraTags));
        String element = "{\"type\":\"node\",\"id\":" + osmId.substring(osmId.indexOf('/') + 1)
                + ",\"lat\":51.34,\"lon\":6.59,\"tags\":{" + tags + "}}";
        return transactions.execute(status -> {
            UUID documentId = Uuids.v7();
            jdbc.update("""
                    insert into raw_document (id, source, external_id, content_type, content, content_hash, fetched_at)
                    values (?, 'OSM', ?, 'application/json', ?, md5(?), now())
                    """, documentId, osmId, element, element);
            events.publishEvent(new RawDocumentStored(documentId, campaignId, SourceType.OSM, osmId));
            return documentId;
        });
    }

    private String status() {
        return jdbc.queryForList("select status from organization_classification", String.class).stream()
                .findFirst()
                .orElse(null);
    }

    private Integer count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    /** The listener has processed this document: its fields have provenance rows. */
    private void awaitProcessed(UUID documentId) {
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(jdbc.queryForObject(
                                "select count(*) from field_provenance where raw_document_id = ?",
                                Integer.class,
                                documentId))
                        .isPositive());
    }
}
