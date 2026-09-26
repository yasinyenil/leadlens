package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import dev.leadlens.shared.Uuids;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** S3-01: a lead's status and history through the API. */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class LeadActivityIT {

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;
    private UUID campaignId;
    private UUID organizationId;
    private UUID leadId;

    LeadActivityIT(MockMvcTester mvc, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void seed() {
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaignId);
        organizationId = organization("Rheinlager Krefeld GmbH");
        leadId = lead(campaignId, organizationId);
    }

    @Test
    void changeStatus_newStatus_isStoredAndWrittenIntoTheHistory() {
        MvcTestResult result = patch(leadId, "{\"status\": \"QUALIFIED\"}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("QUALIFIED");
        assertThat(result).bodyJson().extractingPath("$.campaignName").isEqualTo("Warehouse NRW");
        assertThat(history()).bodyJson().extractingPath("$[0].type").isEqualTo("STATUS_CHANGE");
        assertThat(history()).bodyJson().extractingPath("$[0].body").isEqualTo("NEW → QUALIFIED");
        assertThat(history()).bodyJson().extractingPath("$[0].author").isEqualTo("admin");
        assertThat(mvc.get()
                        .uri("/api/v1/campaigns/{id}/leads", campaignId)
                        .param("status", "QUALIFIED")
                        .exchange())
                .bodyJson()
                .extractingPath("$.items")
                .asArray()
                .hasSize(1);
    }

    @Test
    void changeStatus_sameStatus_writesNothing() {
        patch(leadId, "{\"status\": \"CONTACTED\"}");
        patch(leadId, "{\"status\": \"contacted\"}");

        assertThat(history()).bodyJson().extractingPath("$").asArray().hasSize(1);
    }

    @Test
    void changeStatus_unknownStatusOrLead_isRejected() {
        assertThat(patch(leadId, "{\"status\": \"MAYBE\"}")).hasStatus(400);
        assertThat(patch(Uuids.v7(), "{\"status\": \"WON\"}")).hasStatus(404);
    }

    @Test
    void addActivity_note_appearsNewestFirst() {
        assertThat(addActivity("{\"type\": \"CALL\", \"body\": \"Reached the warehouse manager\"}"))
                .hasStatus(201);
        assertThat(addActivity("{\"type\": \"NOTE\", \"body\": \"Wants an offer in Q4\"}"))
                .hasStatus(201);

        MvcTestResult history = history();

        assertThat(history).bodyJson().extractingPath("$[*].type").asArray().containsExactly("NOTE", "CALL");
        assertThat(history).bodyJson().extractingPath("$[0].body").isEqualTo("Wants an offer in Q4");
    }

    @Test
    void addActivity_systemTypeOrEmptyBody_isRejected() {
        assertThat(addActivity("{\"type\": \"STATUS_CHANGE\", \"body\": \"NEW → WON\"}"))
                .hasStatus(400);
        assertThat(addActivity("{\"type\": \"NOTE\", \"body\": \" \"}")).hasStatus(400);
        assertThat(history()).bodyJson().extractingPath("$").asArray().isEmpty();
    }

    @Test
    void leadsOfOrganization_mergedId_answersForTheSurvivor() {
        UUID merged = organization("Rheinlager Krefeld");
        jdbc.update("update organization set merged_into = ? where id = ?", organizationId, merged);

        MvcTestResult result =
                mvc.get().uri("/api/v1/organizations/{id}/leads", merged).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$[*].id").asArray().containsExactly(leadId.toString());
        assertThat(result).bodyJson().extractingPath("$[0].status").isEqualTo("NEW");
    }

    private MvcTestResult patch(UUID lead, String body) {
        return mvc.patch()
                .uri("/api/v1/leads/{id}", lead)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult addActivity(String body) {
        return mvc.post()
                .uri("/api/v1/leads/{id}/activities", leadId)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
    }

    private MvcTestResult history() {
        return mvc.get().uri("/api/v1/leads/{id}/activities", leadId).exchange();
    }

    private UUID organization(String name) {
        UUID id = Uuids.v7();
        jdbc.update("insert into organization (id, name, name_normalized) values (?, ?, lower(?))", id, name, name);
        return id;
    }

    private UUID lead(UUID campaign, UUID organization) {
        UUID id = Uuids.v7();
        jdbc.update("""
                insert into lead (id, campaign_id, organization_id, score, score_breakdown, first_seen_at, last_scored_at)
                values (?, ?, ?, 0, '[]'::jsonb, now(), '-infinity')
                """, id, campaign, organization);
        return id;
    }
}
