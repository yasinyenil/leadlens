package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.shared.Uuids;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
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
 * S2-07: the dashboard KPIs of a campaign against a real database. Leads are inserted directly with the status, score
 * and first sighting each KPI looks at.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser
class CampaignStatsIT {

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;
    private UUID campaignId;

    CampaignStatsIT(MockMvcTester mvc, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void createCampaign() {
        campaignId = campaign();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from lead");
        jdbc.update("delete from organization");
        jdbc.update("delete from campaign");
    }

    @Test
    void stats_mixedLeads_countsEveryKpi() {
        lead(campaignId, "NEW", 40, "0 days");
        lead(campaignId, "NEW", 60, "3 days");
        lead(campaignId, "QUALIFIED", 80, "10 days");
        lead(campaignId, "WON", 90, "20 days");
        lead(campaignId, "LOST", 20, "40 days");
        unscoredLead(campaignId);
        lead(campaign(), "QUALIFIED", 99, "0 days"); // another campaign's lead counts nowhere here

        MvcTestResult stats = stats(campaignId);

        assertThat(stats).hasStatusOk();
        assertThat(stats).bodyJson().extractingPath("$.leadsTotal").isEqualTo(6);
        assertThat(stats).bodyJson().extractingPath("$.newLast7Days").isEqualTo(2);
        assertThat(stats).bodyJson().extractingPath("$.qualified").isEqualTo(2);
        assertThat(stats).bodyJson().extractingPath("$.scoredLeads").isEqualTo(5);
        assertThat(stats).bodyJson().extractingPath("$.averageScore").isEqualTo(58); // (40+60+80+90+20)/5
        assertThat(stats)
                .bodyJson()
                .extractingPath("$.byStatus[*].status")
                .asArray()
                .containsExactly("NEW", "QUALIFIED", "CONTACTED", "WON", "LOST", "DISQUALIFIED");
        assertThat(stats)
                .bodyJson()
                .extractingPath("$.byStatus[*].count")
                .asArray()
                .containsExactly(3, 1, 0, 1, 1, 0);
    }

    @Test
    void stats_newPerDay_coversThirtyDaysInGermanTimeWithZeros() {
        lead(campaignId, "NEW", 50, "0 days");
        lead(campaignId, "NEW", 50, "0 days");
        lead(campaignId, "NEW", 50, "3 days");
        lead(campaignId, "NEW", 50, "45 days");

        MvcTestResult stats = stats(campaignId);

        LocalDate today = LocalDate.now(ZoneId.of("Europe/Berlin"));
        assertThat(stats).bodyJson().extractingPath("$.newPerDay").asArray().hasSize(30);
        assertThat(stats).bodyJson().extractingPath("$.newPerDay[29].date").isEqualTo(today.toString());
        assertThat(stats).bodyJson().extractingPath("$.newPerDay[29].count").isEqualTo(2);
        assertThat(stats)
                .bodyJson()
                .extractingPath("$.newPerDay[0].date")
                .isEqualTo(today.minusDays(29).toString());
        assertThat(stats)
                .bodyJson()
                .extractingPath("$.newPerDay[*].count")
                .asArray()
                .filteredOn(count -> !Integer.valueOf(0).equals(count))
                .hasSize(2);
    }

    @Test
    void stats_campaignWithoutLeads_hasNoAverageAndZeros() {
        MvcTestResult stats = stats(campaignId);

        assertThat(stats).bodyJson().extractingPath("$.leadsTotal").isEqualTo(0);
        assertThat(stats).bodyJson().extractingPath("$.averageScore").isNull();
        assertThat(stats).bodyJson().extractingPath("$.newPerDay").asArray().hasSize(30);
    }

    @Test
    void stats_unknownCampaign_isNotFound() {
        assertThat(stats(Uuids.v7())).hasStatus(404);
    }

    private MvcTestResult stats(UUID campaign) {
        return mvc.get().uri("/api/v1/campaigns/{id}/stats", campaign).exchange();
    }

    private UUID campaign() {
        UUID id = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, id);
        return id;
    }

    private void lead(UUID campaign, String status, int score, String age) {
        insertLead(campaign, status, score, age, "now()");
    }

    private void unscoredLead(UUID campaign) {
        insertLead(campaign, "NEW", 0, "30 days", "'-infinity'");
    }

    private void insertLead(UUID campaign, String status, int score, String age, String lastScoredAt) {
        UUID organization = Uuids.v7();
        jdbc.update(
                "insert into organization (id, name, name_normalized) values (?, ?, ?)",
                organization,
                "Firma " + organization,
                "firma " + organization);
        jdbc.update("""
                insert into lead (id, campaign_id, organization_id, score, score_breakdown, status,
                                  first_seen_at, last_scored_at)
                values (?, ?, ?, ?, '[]'::jsonb, ?, now() - cast(? as interval), %s)
                """.formatted(lastScoredAt), Uuids.v7(), campaign, organization, score, status, age);
    }
}
