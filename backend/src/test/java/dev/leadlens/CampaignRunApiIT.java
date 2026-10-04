package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import dev.leadlens.shared.Uuids;
import java.time.Duration;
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
 * S1-12: pressing "run now" (docs/10).
 *
 * <p>The OSM connector is not stubbed here, so the run reaches Overpass and fails without a contact address. That
 * is the point of these tests: they check that a run is created, refused or recorded, not what a connector returns.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class CampaignRunApiIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;
    private UUID campaignId;

    CampaignRunApiIT(MockMvcTester mvc, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void seed() {
        jdbc.update("delete from source_run");
        jdbc.update("delete from campaign_run");
        jdbc.update("delete from campaign_keyword");
        jdbc.update("delete from campaign");

        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaignId);
    }

    @Test
    void start_campaignWithApprovedKeywords_isAcceptedAndRecorded() {
        approve("building=warehouse", "OSM_TAG");

        MvcTestResult result = mvc.post()
                .uri("/api/v1/campaigns/" + campaignId + "/runs")
                .with(csrf())
                .exchange();

        assertThat(result).hasStatus(202);
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("RUNNING");
        assertThat(result).bodyJson().extractingPath("$.triggeredBy").isEqualTo("admin");
    }

    @Test
    void list_campaignThatHasRun_carriesItsNewestRun() {
        // S3-23: the campaign list says when each campaign last ran and how that ended
        jdbc.update("""
                insert into campaign_run (id, campaign_id, status, triggered_by, started_at, finished_at)
                values (?, ?, 'FAILED', 'admin', now() - interval '2 days', now() - interval '2 days'),
                       (?, ?, 'SUCCEEDED', 'schedule', now() - interval '1 hour', now() - interval '50 minutes')
                """, Uuids.v7(), campaignId, Uuids.v7(), campaignId);

        MvcTestResult result = mvc.get().uri("/api/v1/campaigns").exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.items[0].lastRunStatus").isEqualTo("SUCCEEDED");
        assertThat(result).bodyJson().extractingPath("$.items[0].lastRunAt").isNotNull();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.items[0].lastRunFinishedAt")
                .isNotNull();
    }

    @Test
    void get_campaignThatIsRunning_saysSoAndHasNoEnd() {
        jdbc.update("""
                insert into campaign_run (id, campaign_id, status, triggered_by, started_at)
                values (?, ?, 'RUNNING', 'admin', now())
                """, Uuids.v7(), campaignId);

        MvcTestResult result = mvc.get().uri("/api/v1/campaigns/" + campaignId).exchange();

        assertThat(result).bodyJson().extractingPath("$.lastRunStatus").isEqualTo("RUNNING");
        assertThat(result).bodyJson().extractingPath("$.lastRunFinishedAt").isNull();
    }

    @Test
    void list_campaignThatNeverRan_hasNoLastRun() {
        MvcTestResult result = mvc.get().uri("/api/v1/campaigns").exchange();

        assertThat(result).bodyJson().extractingPath("$.items[0].lastRunAt").isNull();
        assertThat(result).bodyJson().extractingPath("$.items[0].lastRunStatus").isNull();
    }

    @Test
    void start_withoutApprovedKeywords_isRefused() {
        // an empty query would match every named thing in the Bundesland (docs/08)
        MvcTestResult result = mvc.post()
                .uri("/api/v1/campaigns/" + campaignId + "/runs")
                .with(csrf())
                .exchange();

        assertThat(result).hasStatus(409);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("approved keywords");
    }

    @Test
    void start_keywordThatIsNotApproved_countsAsNone() {
        jdbc.update("""
                insert into campaign_keyword (id, campaign_id, term, kind, approved)
                values (?, ?, 'building=warehouse', 'OSM_TAG', false)
                """, Uuids.v7(), campaignId);

        assertThat(mvc.post()
                        .uri("/api/v1/campaigns/" + campaignId + "/runs")
                        .with(csrf())
                        .exchange())
                .hasStatus(409);
    }

    @Test
    void start_archivedCampaign_isRefused() {
        approve("building=warehouse", "OSM_TAG");
        jdbc.update("update campaign set status = 'ARCHIVED' where id = ?", campaignId);

        assertThat(mvc.post()
                        .uri("/api/v1/campaigns/" + campaignId + "/runs")
                        .with(csrf())
                        .exchange())
                .hasStatus(409);
    }

    @Test
    void start_unknownCampaign_isNotFound() {
        assertThat(mvc.post()
                        .uri("/api/v1/campaigns/" + Uuids.v7() + "/runs")
                        .with(csrf())
                        .exchange())
                .hasStatus(404);
    }

    @Test
    void start_twiceInARow_isRefusedWhileTheFirstIsRunning() {
        approve("building=warehouse", "OSM_TAG");
        jdbc.update("""
                insert into campaign_run (id, campaign_id, status, triggered_by, started_at)
                values (?, ?, 'RUNNING', 'admin', now())
                """, Uuids.v7(), campaignId);

        // Overpass allows a handful of queries a day; two runs racing is the fastest way to spend them
        assertThat(mvc.post()
                        .uri("/api/v1/campaigns/" + campaignId + "/runs")
                        .with(csrf())
                        .exchange())
                .hasStatus(409);
    }

    @Test
    void run_afterTheSourcesHaveBeenTried_isClosedWithAnOutcomePerSource() {
        approve("building=warehouse", "OSM_TAG");

        mvc.post().uri("/api/v1/campaigns/" + campaignId + "/runs").with(csrf()).exchange();

        // The listener is asynchronous, and the OSM connector fails without a contact address, which is a
        // perfectly good way to prove the run is closed and recorded either way.
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(jdbc.queryForObject(
                                "select status from campaign_run where campaign_id = ?", String.class, campaignId))
                        .isNotEqualTo("RUNNING"));

        String outcomes = jdbc.queryForObject(
                "select outcomes::text from campaign_run where campaign_id = ?", String.class, campaignId);
        assertThat(outcomes).contains("OSM");
        assertThat(jdbc.queryForObject(
                        "select count(*) from source_run where campaign_run_id is not null", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void history_afterARun_listsIt() {
        approve("building=warehouse", "OSM_TAG");
        mvc.post().uri("/api/v1/campaigns/" + campaignId + "/runs").with(csrf()).exchange();

        MvcTestResult result =
                mvc.get().uri("/api/v1/campaigns/" + campaignId + "/runs").exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$").asArray().hasSize(1);
    }

    @Test
    void keywords_savedThenRead_comeBackUnchanged() {
        MvcTestResult saved = mvc.put()
                .uri("/api/v1/campaigns/" + campaignId + "/keywords")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"keywords":[
                          {"term":"building=warehouse","kind":"OSM_TAG","approved":true},
                          {"term":"Logistikzentrum","kind":"SEED","approved":false}
                        ]}
                        """)
                .with(csrf())
                .exchange();

        assertThat(saved).hasStatusOk();
        assertThat(saved).bodyJson().extractingPath("$").asArray().hasSize(2);
        assertThat(mvc.get()
                        .uri("/api/v1/campaigns/" + campaignId + "/keywords")
                        .exchange())
                .bodyJson()
                .extractingPath("$[?(@.kind=='SEED')].approved")
                .asArray()
                .containsExactly(false);
    }

    @Test
    void keywords_areReplacedNotMerged() {
        save("building=warehouse", "OSM_TAG");

        save("shop=wholesale", "OSM_TAG");

        assertThat(mvc.get()
                        .uri("/api/v1/campaigns/" + campaignId + "/keywords")
                        .exchange())
                .bodyJson()
                .extractingPath("$[*].term")
                .asArray()
                .containsExactly("shop=wholesale");
    }

    @Test
    void keywords_osmTagThatIsNotAKeyValuePair_isRejected() {
        MvcTestResult result = mvc.put()
                .uri("/api/v1/campaigns/" + campaignId + "/keywords")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"keywords\":[{\"term\":\"warehouse\",\"kind\":\"OSM_TAG\",\"approved\":true}]}")
                .with(csrf())
                .exchange();

        // the connector would silently drop it, and the run would find nothing for no visible reason
        assertThat(result).hasStatus(400);
    }

    // --- helpers ---------------------------------------------------------------

    private void approve(String term, String kind) {
        jdbc.update("""
                insert into campaign_keyword (id, campaign_id, term, kind, approved)
                values (?, ?, ?, ?, true)
                """, Uuids.v7(), campaignId, term, kind);
    }

    private void save(String term, String kind) {
        mvc.put()
                .uri("/api/v1/campaigns/" + campaignId + "/keywords")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"keywords\":[{\"term\":\"" + term + "\",\"kind\":\"" + kind + "\",\"approved\":true}]}")
                .with(csrf())
                .exchange();
    }
}
