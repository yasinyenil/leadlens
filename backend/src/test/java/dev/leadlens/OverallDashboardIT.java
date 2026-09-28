package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;

import dev.leadlens.shared.Uuids;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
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

/**
 * S3-16: the dashboard opens on every campaign at once, and it can say what the application is working on. Before
 * this, a dashboard could only ever show one campaign, and the background work after a run was invisible.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class OverallDashboardIT {

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;
    private UUID warehouses;
    private UUID energy;

    OverallDashboardIT(MockMvcTester mvc, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void seed() {
        jdbc.update("delete from lead");
        jdbc.update("delete from campaign_run");
        jdbc.update("delete from organization");
        jdbc.update("delete from campaign");

        warehouses = campaign("Warehouses NRW");
        energy = campaign("Energy NRW");
        lead(warehouses, "NEW");
        lead(warehouses, "QUALIFIED");
        lead(energy, "NEW");
    }

    @Test
    void overallStats_countsEveryCampaign() {
        MvcTestResult result = mvc.get().uri("/api/v1/stats").exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.leadsTotal").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.qualified").isEqualTo(1);
        // the 30-day chart is always a full 30 days, zeroes included, so the dashboard draws a stable axis
        assertThat(result).bodyJson().extractingPath("$.newPerDay").asArray().hasSize(30);
    }

    @Test
    void campaignStats_stillCountsOnlyThatCampaign() {
        MvcTestResult result =
                mvc.get().uri("/api/v1/campaigns/" + energy + "/stats").exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.leadsTotal").isEqualTo(1);
    }

    @Test
    void runs_areListedAcrossCampaignsNewestFirst() {
        run(warehouses, "SUCCEEDED");
        run(energy, "RUNNING");

        MvcTestResult result = mvc.get().uri("/api/v1/runs").exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.length()").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$[0].campaignId").isEqualTo(energy.toString());
        assertThat(result).bodyJson().extractingPath("$[0].status").isEqualTo("RUNNING");
    }

    @Test
    void runs_limitIsRespected() {
        run(warehouses, "SUCCEEDED");
        run(energy, "SUCCEEDED");

        MvcTestResult result = mvc.get().uri("/api/v1/runs?limit=1").exchange();

        assertThat(result).bodyJson().extractingPath("$.length()").isEqualTo(1);
    }

    @Test
    void workStatus_isAnsweredEvenWithoutABackgroundJobServer() {
        // the tests run with jobrunr disabled, so there is no job table: the answer is "nothing running", not a 500
        MvcTestResult result = mvc.get().uri("/api/v1/system/work").exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.jobs").asArray().isEmpty();
        assertThat(result).bodyJson().extractingPath("$.running").asArray().isEmpty();
        assertThat(result).bodyJson().extractingPath("$.queuedRecords").isNotNull();
    }

    @Test
    void workStatus_needsALogin() {
        assertThat(mvc.get().uri("/api/v1/system/work").with(anonymous()).exchange())
                .hasStatus(401);
    }

    private UUID campaign(String name) {
        UUID id = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, ?, 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, id, name);
        return id;
    }

    private void lead(UUID campaignId, String status) {
        UUID organizationId = Uuids.v7();
        jdbc.update("insert into organization (id, name, name_normalized) values (?, ?, ?)", organizationId, "X", "x");
        jdbc.update("""
                insert into lead (id, campaign_id, organization_id, score, score_breakdown, status,
                                  first_seen_at, last_scored_at)
                values (?, ?, ?, 0, '{}'::jsonb, ?, now(), '-infinity')
                """, Uuids.v7(), campaignId, organizationId, status);
    }

    private void run(UUID campaignId, String status) {
        jdbc.update("""
                insert into campaign_run (id, campaign_id, status, triggered_by, started_at)
                values (?, ?, ?, 'admin', clock_timestamp())
                """, Uuids.v7(), campaignId, status);
    }
}
