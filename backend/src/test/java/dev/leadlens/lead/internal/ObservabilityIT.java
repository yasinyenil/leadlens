package dev.leadlens.lead.internal;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.internal.RawDocumentStore;
import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.shared.Uuids;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** S3-06: Prometheus reads the metrics with its token, nobody else without a session, and the custom metrics show. */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ObservabilityIT {

    /** leadlens.metrics.token of the test profile. */
    private static final String TOKEN = "test-scrape-token";

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;
    private final LeadMetrics leadMetrics;
    private final RawDocumentStore documents;

    ObservabilityIT(MockMvcTester mvc, JdbcTemplate jdbc, LeadMetrics leadMetrics, RawDocumentStore documents) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.leadMetrics = leadMetrics;
        this.documents = documents;
    }

    @Test
    void scrape_withoutCredentials_isUnauthorized() {
        assertThat(mvc.get().uri("/actuator/prometheus").exchange()).hasStatus(401);
    }

    @Test
    void scrape_wrongToken_isForbidden() {
        MvcTestResult result = mvc.get()
                .uri("/actuator/prometheus")
                .header("Authorization", "Bearer not-the-token")
                .exchange();

        assertThat(result.getResponse().getStatus()).isIn(401, 403);
    }

    @Test
    @WithMockUser(username = "admin")
    void scrape_loggedInOperator_canRead() {
        assertThat(mvc.get().uri("/actuator/prometheus").exchange()).hasStatusOk();
    }

    @Test
    void scrape_withToken_showsDocumentsLeadsAndJobs() throws Exception {
        UUID run = Uuids.v7();
        jdbc.update("insert into source_run (id, source, status, started_at) values (?, 'OSM', 'RUNNING', now())", run);
        documents.store(run, RawDocumentDraft.json(SourceType.OSM, "node/42", "{\"name\": \"Rheinlager\"}"));
        UUID campaign = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaign);
        for (String name : new String[] {"Rheinlager Krefeld GmbH", "Kühlhaus Köln GmbH"}) {
            UUID organization = Uuids.v7();
            jdbc.update(
                    "insert into organization (id, name, name_normalized) values (?, ?, lower(?))",
                    organization,
                    name,
                    name);
            jdbc.update("""
                    insert into lead (id, campaign_id, organization_id, score, score_breakdown, first_seen_at,
                                      last_scored_at)
                    values (?, ?, ?, 0, '[]'::jsonb, now(), '-infinity')
                    """, Uuids.v7(), campaign, organization);
        }
        leadMetrics.refresh();

        MvcTestResult result = mvc.get()
                .uri("/actuator/prometheus")
                .header("Authorization", "Bearer " + TOKEN)
                .exchange();

        assertThat(result).hasStatusOk();
        assertThat(result.getResponse().getContentAsString())
                .contains("leadlens_documents_total{source=\"OSM\"}")
                .contains("leadlens_leads{campaign=\"Warehouse NRW\",status=\"NEW\"} 2.0")
                .contains("jobrunr_");
    }
}
