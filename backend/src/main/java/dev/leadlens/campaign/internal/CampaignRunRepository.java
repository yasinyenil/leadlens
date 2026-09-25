package dev.leadlens.campaign.internal;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The {@code campaign_run} rows of docs/07: one per press of "run now", with what each source produced. */
@Repository
class CampaignRunRepository {

    private final JdbcClient jdbc;

    CampaignRunRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @throws org.springframework.dao.DuplicateKeyException when the campaign is already running, which the unique
     *     partial index enforces rather than a read-then-write that two requests could both pass
     */
    void start(UUID runId, UUID campaignId, String triggeredBy) {
        jdbc.sql("""
                        insert into campaign_run (id, campaign_id, status, triggered_by, started_at)
                        values (:id, :campaignId, 'RUNNING', :triggeredBy, now())
                        """)
                .param("id", runId)
                .param("campaignId", campaignId)
                .param("triggeredBy", triggeredBy)
                .update();
    }

    void finish(UUID runId, String status, String outcomesJson, @Nullable String error) {
        jdbc.sql("""
                        update campaign_run
                           set status = :status, finished_at = now(), outcomes = :outcomes::jsonb, error = :error
                         where id = :id
                        """)
                .param("status", status)
                .param("outcomes", outcomesJson)
                .param("error", error)
                .param("id", runId)
                .update();
    }

    Optional<RunRow> find(UUID runId) {
        return query("where id = :id", "id", runId).stream().findFirst();
    }

    List<RunRow> findByCampaign(UUID campaignId, int limit) {
        return jdbc.sql("""
                        select id, campaign_id, status, triggered_by, started_at, finished_at, outcomes, error
                          from campaign_run
                         where campaign_id = :campaignId
                         order by started_at desc
                         limit :limit
                        """)
                .param("campaignId", campaignId)
                .param("limit", limit)
                .query(CampaignRunRepository::toRow)
                .list();
    }

    private List<RunRow> query(String where, String param, UUID value) {
        return jdbc.sql("""
                        select id, campaign_id, status, triggered_by, started_at, finished_at, outcomes, error
                          from campaign_run
                        """ + where)
                .param(param, value)
                .query(CampaignRunRepository::toRow)
                .list();
    }

    private static RunRow toRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        OffsetDateTime finished = rs.getObject("finished_at", OffsetDateTime.class);
        return new RunRow(
                rs.getObject("id", UUID.class),
                rs.getObject("campaign_id", UUID.class),
                rs.getString("status"),
                rs.getString("triggered_by"),
                rs.getObject("started_at", OffsetDateTime.class).toInstant(),
                finished == null ? null : finished.toInstant(),
                rs.getString("outcomes"),
                rs.getString("error"));
    }

    record RunRow(
            UUID id,
            UUID campaignId,
            String status,
            String triggeredBy,
            Instant startedAt,
            @Nullable Instant finishedAt,
            String outcomesJson,
            @Nullable String error) {}
}
