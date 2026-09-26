package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import dev.leadlens.campaign.internal.ScheduledCampaignRunJob;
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

/**
 * S2-08: a campaign's schedule becomes a JobRunr recurring job, follows the campaign's status, and starts the same
 * run as "Run now". The background job server is off in tests, so the job is called directly.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class CampaignScheduleIT {

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;
    private final ScheduledCampaignRunJob scheduledRun;

    CampaignScheduleIT(MockMvcTester mvc, JdbcTemplate jdbc, ScheduledCampaignRunJob scheduledRun) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.scheduledRun = scheduledRun;
    }

    @BeforeEach
    void cleanUp() {
        jdbc.update("delete from source_run");
        jdbc.update("delete from campaign_run");
        jdbc.update("delete from campaign_keyword");
        jdbc.update("delete from campaign");
        jdbc.update("delete from jobrunr_recurring_jobs where id like 'campaign-run-%'");
    }

    @Test
    void create_withSchedule_registersARecurringJobAndShowsTheNextRun() {
        MvcTestResult created = create("0 2 * * *");

        assertThat(created).hasStatus(201);
        assertThat(created).bodyJson().extractingPath("$.scheduleCron").isEqualTo("0 2 * * *");
        assertThat(created).bodyJson().extractingPath("$.nextRunAt").isNotNull();
        assertThat(recurringJobs()).containsExactly("campaign-run-" + id(created));
    }

    @Test
    void create_withoutSchedule_isManualOnly() {
        MvcTestResult created = create(null);

        assertThat(created).bodyJson().extractingPath("$.nextRunAt").isNull();
        assertThat(recurringJobs()).isEmpty();
    }

    @Test
    void patch_pauseResumeAndClear_followTheCampaign() {
        UUID id = id(create("30 6 * * 1"));

        assertThat(patch(id, "{\"status\":\"PAUSED\"}"))
                .bodyJson()
                .extractingPath("$.nextRunAt")
                .isNull();
        assertThat(recurringJobs()).isEmpty();

        patch(id, "{\"status\":\"ACTIVE\"}");
        assertThat(recurringJobs()).containsExactly("campaign-run-" + id);

        patch(id, "{\"scheduleCron\":\"\"}");
        assertThat(recurringJobs()).isEmpty();
    }

    @Test
    void archive_removesTheRecurringJob() {
        UUID id = id(create("0 2 * * *"));

        assertThat(mvc.delete().uri("/api/v1/campaigns/{id}", id).with(csrf()).exchange())
                .hasStatus(204);

        assertThat(recurringJobs()).isEmpty();
    }

    @Test
    void create_moreOftenThanHourly_isRejected() {
        MvcTestResult result = create("*/5 * * * *");

        assertThat(result).hasStatus(400);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("once an hour");
        assertThat(recurringJobs()).isEmpty();
    }

    @Test
    void scheduledRun_startsARunTriggeredByTheSchedule() {
        UUID id = id(create("0 2 * * *"));
        approve(id);

        scheduledRun.run(id);

        assertThat(jdbc.queryForList("select triggered_by from campaign_run where campaign_id = ?", String.class, id))
                .containsExactly("schedule");
    }

    @Test
    void scheduledRun_whileTheLastOneStillRuns_isSkippedWithoutFailing() {
        UUID id = id(create("0 2 * * *"));
        approve(id);
        jdbc.update("""
                insert into campaign_run (id, campaign_id, status, triggered_by, started_at)
                values (?, ?, 'RUNNING', 'admin', now())
                """, Uuids.v7(), id);

        scheduledRun.run(id);

        assertThat(jdbc.queryForObject("select count(*) from campaign_run where campaign_id = ?", Integer.class, id))
                .isOne();
    }

    // --- helpers ---------------------------------------------------------------

    private MvcTestResult create(String cron) {
        String schedule = cron == null ? "" : ",\"scheduleCron\":\"" + cron + "\"";
        return mvc.post()
                .uri("/api/v1/campaigns")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Warehouse NRW\",\"regionType\":\"ADMIN_AREA\",\"regionCode\":\"DE-NW\","
                        + "\"sources\":[\"OSM\"]" + schedule + "}")
                .exchange();
    }

    private MvcTestResult patch(UUID id, String body) {
        MvcTestResult result = mvc.patch()
                .uri("/api/v1/campaigns/{id}", id)
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange();
        assertThat(result).hasStatusOk();
        return result;
    }

    private void approve(UUID campaignId) {
        jdbc.update("""
                insert into campaign_keyword (id, campaign_id, term, kind, approved)
                values (?, ?, 'building=warehouse', 'OSM_TAG', true)
                """, Uuids.v7(), campaignId);
    }

    private java.util.List<String> recurringJobs() {
        return jdbc.queryForList(
                "select trim(id) from jobrunr_recurring_jobs where id like 'campaign-run-%' order by id", String.class);
    }

    private static UUID id(MvcTestResult result) {
        try {
            return UUID.fromString(new tools.jackson.databind.ObjectMapper()
                    .readTree(result.getResponse().getContentAsString())
                    .get("id")
                    .asString());
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}
