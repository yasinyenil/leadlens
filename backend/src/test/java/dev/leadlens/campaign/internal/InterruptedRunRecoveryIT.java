package dev.leadlens.campaign.internal;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.shared.Uuids;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * S3-14: a run only ends when the thread that owns it writes the result, so a restart in the middle left the row
 * RUNNING and the unique partial index then refused every new run of that campaign with 409.
 */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class InterruptedRunRecoveryIT {

    private final CampaignRunRepository runs;
    private final JdbcTemplate jdbc;
    private UUID campaignId;

    InterruptedRunRecoveryIT(CampaignRunRepository runs, JdbcTemplate jdbc) {
        this.runs = runs;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void seed() {
        jdbc.update("delete from source_run");
        jdbc.update("delete from campaign_run");
        jdbc.update("delete from campaign");

        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaignId);
    }

    @Test
    void failInterrupted_runLeftRunning_isFailedWithTheReasonSoTheCampaignCanRunAgain() {
        UUID runId = Uuids.v7();
        runs.start(runId, campaignId, "admin");

        assertThat(runs.failInterrupted("restarted")).isEqualTo(1);

        CampaignRunRepository.RunRow row = runs.find(runId).orElseThrow();
        assertThat(row.status()).isEqualTo("FAILED");
        assertThat(row.finishedAt()).isNotNull();
        assertThat(row.error()).isEqualTo("restarted");
        // the unique partial index only refuses a second RUNNING row, so the campaign can be started again
        runs.start(Uuids.v7(), campaignId, "admin");
    }

    @Test
    void failInterrupted_nothingRunning_changesNothing() {
        assertThat(runs.failInterrupted("restarted")).isZero();
    }

    @Test
    void failInterrupted_aFinishedRun_isLeftAlone() {
        UUID runId = Uuids.v7();
        runs.start(runId, campaignId, "admin");
        runs.finish(runId, "SUCCEEDED", "[]", null);

        assertThat(runs.failInterrupted("restarted")).isZero();
        assertThat(runs.find(runId).orElseThrow().status()).isEqualTo("SUCCEEDED");
    }
}
