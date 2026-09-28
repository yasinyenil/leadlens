package dev.leadlens.collection.internal;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.shared.Uuids;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The {@code source_run} audit row of docs/07: one per source and campaign run, with its statistics. */
@Repository
public class SourceRunRepository {

    private final JdbcClient jdbc;

    SourceRunRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @param campaignRunId the run that triggered this, so the history can show what each source did */
    public UUID start(UUID campaignId, SourceType source, @Nullable UUID campaignRunId) {
        UUID id = Uuids.v7();
        jdbc.sql("""
                        insert into source_run (id, campaign_id, campaign_run_id, source, status, started_at)
                        values (:id, :campaignId, :campaignRunId, :source, 'RUNNING', now())
                        """)
                .param("id", id)
                .param("campaignId", campaignId)
                .param("campaignRunId", campaignRunId)
                .param("source", source.name())
                .update();
        return id;
    }

    /** Like the campaign run above: a source left RUNNING by a restart would show as running forever (S3-14). */
    public int failInterrupted(String reason) {
        return jdbc.sql("""
                        update source_run
                           set status = 'FAILED', finished_at = clock_timestamp(), error = :reason
                         where status = 'RUNNING'
                        """).param("reason", reason).update();
    }

    public void finish(UUID runId, String status, int fetched, int stored, int unchanged, @Nullable String error) {
        jdbc.sql("""
                        update source_run
                           set status = :status,
                               finished_at = clock_timestamp(),
                               stats = jsonb_build_object('fetched', :fetched, 'new', :stored,
                                                          'unchanged', :unchanged),
                               error = :error
                         where id = :id
                        """)
                .param("status", status)
                .param("fetched", fetched)
                .param("stored", stored)
                .param("unchanged", unchanged)
                .param("error", error)
                .param("id", runId)
                .update();
    }
}
