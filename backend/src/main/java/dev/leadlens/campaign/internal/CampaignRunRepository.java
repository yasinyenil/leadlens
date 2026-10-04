package dev.leadlens.campaign.internal;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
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

    /** {@code clock_timestamp()}, not {@code now()}: the latter is the transaction's start, so every run that
     * committed once looked as if it had finished in the same millisecond it began (S3-14). */
    void finish(UUID runId, String status, String outcomesJson, @Nullable String error) {
        jdbc.sql("""
                        update campaign_run
                           set status = :status, finished_at = clock_timestamp(), outcomes = :outcomes::jsonb, error = :error
                         where id = :id
                        """)
                .param("status", status)
                .param("outcomes", outcomesJson)
                .param("error", error)
                .param("id", runId)
                .update();
    }

    /**
     * Marks every run that is still RUNNING as FAILED. Called at startup: a run only ends when the thread that owns
     * it writes its result, so a restart in the middle leaves the row RUNNING forever, and the unique partial index
     * then refuses every new run of that campaign with 409 (S3-14).
     *
     * @return how many runs were left over
     */
    int failInterrupted(String reason) {
        return jdbc.sql("""
                        update campaign_run
                           set status = 'FAILED', finished_at = clock_timestamp(), error = :reason
                         where status = 'RUNNING'
                        """).param("reason", reason).update();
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

    /**
     * The newest run of each of the given campaigns, in one query, for the campaign list (S3-23). A campaign that
     * has never run is simply missing from the map.
     *
     * <p>{@code distinct on} is PostgreSQL's "first row per group" ≈ {@code ROW_NUMBER() OVER (PARTITION BY …) = 1}
     * in T-SQL.
     */
    Map<UUID, RunRow> findLatest(Collection<UUID> campaignIds) {
        if (campaignIds.isEmpty()) {
            return Map.of();
        }
        return jdbc.sql("""
                        select distinct on (campaign_id)
                               id, campaign_id, status, triggered_by, started_at, finished_at, outcomes, error
                          from campaign_run
                         where campaign_id in (:campaignIds)
                         order by campaign_id, started_at desc
                        """).param("campaignIds", campaignIds).query(CampaignRunRepository::toRow).list().stream()
                .collect(Collectors.toMap(RunRow::campaignId, Function.identity()));
    }

    /** The newest runs of every campaign, for the overall dashboard (S3-16). */
    List<RunRow> findRecent(int limit) {
        return jdbc.sql("""
                        select id, campaign_id, status, triggered_by, started_at, finished_at, outcomes, error
                          from campaign_run
                         order by started_at desc
                         limit :limit
                        """)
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
