package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.shared.Uuids;
import java.time.Duration;
import java.util.UUID;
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
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * S3-03: the suppression list through the API, and the pipeline honouring it: what is on the list is not collected.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class SuppressionIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private UUID campaignId;

    SuppressionIT(
            MockMvcTester mvc, JdbcTemplate jdbc, ApplicationEventPublisher events, TransactionTemplate transactions) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.events = events;
        this.transactions = transactions;
    }

    @BeforeEach
    void createCampaign() {
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaignId);
    }

    @Test
    void add_email_storesOnlyTheHashAndAMaskedHint() {
        MvcTestResult result = add("{\"kind\": \"EMAIL\", \"value\": \"Max.Muster@rheinlager.example\","
                + " \"reason\": \"Objection by phone, 26.09.\"}");

        assertThat(result).hasStatus(201);
        assertThat(result).bodyJson().extractingPath("$.hint").isEqualTo("ma…@rheinlager.example");
        assertThat(result).bodyJson().extractingPath("$.createdBy").isEqualTo("admin");
        String stored = jdbc.queryForObject("select value_hash || hint || reason from suppression_entry", String.class);
        assertThat(stored).doesNotContain("max.muster").doesNotContain("Max.Muster");
        assertThat(jdbc.queryForObject(
                        "select count(*) from audit_event where action = 'SUPPRESSION_ADDED' and actor = 'admin'",
                        Integer.class))
                .isOne();
    }

    @Test
    void add_sameValueTwice_isAConflict() {
        add("{\"kind\": \"DOMAIN\", \"value\": \"rheinlager.example\", \"reason\": \"Art. 21\"}");

        assertThat(add("{\"kind\": \"DOMAIN\", \"value\": \"https://www.Rheinlager.example/\", \"reason\": \"again\"}"))
                .hasStatus(409);
    }

    @Test
    void add_invalidValues_areRejected() {
        assertThat(add("{\"kind\": \"EMAIL\", \"value\": \"not-an-email\", \"reason\": \"x\"}"))
                .hasStatus(400);
        assertThat(add("{\"kind\": \"ORG_REGISTER\", \"value\": \"HRB 1234\", \"reason\": \"x\"}"))
                .hasStatus(400);
        assertThat(add("{\"kind\": \"PERSON_NAME_ORG\", \"value\": \"Max Muster\", \"reason\": \"x\"}"))
                .hasStatus(400);
        assertThat(add("{\"kind\": \"DOMAIN\", \"value\": \"rheinlager.example\", \"reason\": \"\"}"))
                .hasStatus(400);
    }

    @Test
    void listAndRemove_workAndAreAudited() {
        add("{\"kind\": \"PHONE\", \"value\": \"02151 555123\", \"reason\": \"asked not to be called\"}");
        MvcTestResult list = mvc.get().uri("/api/v1/compliance/suppressions").exchange();
        assertThat(list).bodyJson().extractingPath("$[0].hint").isEqualTo("+49 … 23");
        String id = jdbc.queryForObject("select id::text from suppression_entry", String.class);

        assertThat(mvc.delete()
                        .uri("/api/v1/compliance/suppressions/{id}", id)
                        .with(csrf())
                        .exchange())
                .hasStatus(204);

        assertThat(jdbc.queryForObject("select count(*) from suppression_entry", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject(
                        "select count(*) from audit_event where action = 'SUPPRESSION_REMOVED'", Integer.class))
                .isOne();
        assertThat(mvc.delete()
                        .uri("/api/v1/compliance/suppressions/{id}", id)
                        .with(csrf())
                        .exchange())
                .hasStatus(404);
    }

    @Test
    void pipeline_suppressedDomain_collectsNothingAboutTheCompany() {
        add("{\"kind\": \"DOMAIN\", \"value\": \"kein-kontakt.example\", \"reason\": \"Art. 21 objection\"}");

        sighting("node/1", "Kein Kontakt GmbH", "https://www.kein-kontakt.example", null, null);
        sighting("node/2", "Rheinlager Krefeld GmbH", null, null, null);

        // both documents are handled in parallel; the suppressed one must still be missing after a while
        await().during(Duration.ofSeconds(2))
                .atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(jdbc.queryForList("select name from organization", String.class))
                        .containsExactly("Rheinlager Krefeld GmbH"));
    }

    @Test
    void pipeline_suppressedEmailAndPhone_areNotStored() {
        add("{\"kind\": \"EMAIL\", \"value\": \"max.muster@rheinlager.example\", \"reason\": \"objection\"}");
        add("{\"kind\": \"PHONE\", \"value\": \"02151 555999\", \"reason\": \"objection\"}");

        sighting(
                "node/3",
                "Rheinlager Krefeld GmbH",
                null,
                "info@rheinlager.example;max.muster@rheinlager.example",
                "+49 2151 555123;+49 2151 555999");

        await().atMost(TIMEOUT).until(() -> count("contact_point") >= 2);
        assertThat(jdbc.queryForList("select value from contact_point order by value", String.class))
                .containsExactly("+492151555123", "info@rheinlager.example");
    }

    private MvcTestResult add(String body) {
        return mvc.post()
                .uri("/api/v1/compliance/suppressions")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    /** An OSM node; emails and phones separated by ";", as OSM tags write several values. */
    private void sighting(String externalId, String name, String website, String emails, String phones) {
        StringBuilder tags = new StringBuilder("\"name\": \"" + name + "\"");
        if (website != null) {
            tags.append(", \"website\": \"").append(website).append('"');
        }
        if (emails != null) {
            String[] all = emails.split(";");
            tags.append(", \"email\": \"").append(all[0]).append('"');
            if (all.length > 1) {
                tags.append(", \"contact:email\": \"").append(all[1]).append('"');
            }
        }
        if (phones != null) {
            String[] all = phones.split(";");
            tags.append(", \"phone\": \"").append(all[0]).append('"');
            if (all.length > 1) {
                tags.append(", \"contact:phone\": \"").append(all[1]).append('"');
            }
        }
        String content = "{\"type\": \"node\", \"id\": " + Math.abs(externalId.hashCode())
                + ", \"lat\": 51.34, \"lon\": 6.59, \"tags\": {" + tags + "}}";
        transactions.executeWithoutResult(status -> {
            UUID id = Uuids.v7();
            jdbc.update("""
                    insert into raw_document (id, source, external_id, content_type, content, content_hash, fetched_at)
                    values (?, 'OSM', ?, 'application/json', ?, md5(?), now())
                    """, id, externalId, content, content);
            events.publishEvent(new RawDocumentStored(id, campaignId, SourceType.OSM, externalId));
        });
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
