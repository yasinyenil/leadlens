package dev.leadlens.shared.internal.web;

import dev.leadlens.shared.internal.web.WorkStatus.JobKindStatus;
import dev.leadlens.shared.internal.web.WorkStatus.RunningJob;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads the two queues the application runs on: JobRunr's {@code jobrunr_jobs} and the Modulith event registry's
 * {@code event_publication}. Both are infrastructure tables, owned by those libraries rather than by a module, which
 * is why this lives in {@code shared} and reads them directly instead of going through another module (docs/02).
 */
@Repository
class WorkStatusRepository {

    /**
     * The job kinds the UI knows, matched on the stored method signature. A kind rather than the raw signature: the
     * operator wants to read "reading legal notices", not {@code WebsiteExtractionJob.extract(UUID, UUID)}.
     */
    private static final String KIND = """
            case
              when jobsignature like '%WebsiteCrawlJob%' then 'WEBSITE_CRAWL'
              when jobsignature like '%WebsiteExtractionJob%' then 'LEGAL_NOTICE_READING'
              when jobsignature like '%EmbeddingJob%' then 'EMBEDDING'
              when jobsignature like '%GeocodingJob%' then 'GEOCODING'
              when jobsignature like '%RescoringJob%' then 'RESCORING'
              when jobsignature like '%RetentionJob%' then 'RETENTION'
              when jobsignature like '%ScheduledCampaignRunJob%' then 'SCHEDULED_CAMPAIGN_RUN'
              else 'OTHER'
            end""";

    /** JobRunr stores its timestamps without a zone, in UTC. */
    private static final String DAY_AGO = "(now() at time zone 'utc') - interval '24 hours'";

    private final JdbcClient jdbc;

    WorkStatusRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<JobKindStatus> jobsByKind() {
        return withoutJobTable(
                List.of(),
                () -> jdbc.sql("select " + KIND + """
                         as kind,
                               count(*) filter (where state = 'ENQUEUED') as enqueued,
                               count(*) filter (where state = 'SCHEDULED') as scheduled,
                               count(*) filter (where state = 'PROCESSING') as processing,
                               count(*) filter (where state = 'FAILED' and updatedat > """ + DAY_AGO + """
                               ) as failed,
                               count(*) filter (where state = 'SUCCEEDED' and updatedat > """ + DAY_AGO + """
                               ) as succeeded
                          from jobrunr_jobs
                         group by kind
                         order by kind
                        """)
                        .query((rs, rowNum) -> new JobKindStatus(
                                rs.getString("kind"),
                                rs.getLong("enqueued"),
                                rs.getLong("scheduled"),
                                rs.getLong("processing"),
                                rs.getLong("failed"),
                                rs.getLong("succeeded")))
                        .list());
    }

    List<RunningJob> running(int limit) {
        return withoutJobTable(
                List.of(),
                () -> jdbc.sql("select " + KIND + """
                         as kind, updatedat
                          from jobrunr_jobs
                         where state = 'PROCESSING'
                         order by updatedat
                         limit :limit
                        """)
                        .param("limit", limit)
                        .query((rs, rowNum) -> new RunningJob(
                                rs.getString("kind"),
                                rs.getObject("updatedat", java.time.LocalDateTime.class)
                                        .toInstant(java.time.ZoneOffset.UTC)))
                        .list());
    }

    /** Documents and organizations whose listener has not finished yet: the outbox of docs/02. */
    Queue queuedRecords() {
        return jdbc.sql("""
                        select count(*) as waiting, min(publication_date) as oldest
                          from event_publication
                         where completion_date is null
                        """)
                .query((rs, rowNum) -> {
                    OffsetDateTime oldest = rs.getObject("oldest", OffsetDateTime.class);
                    return new Queue(rs.getLong("waiting"), oldest == null ? null : oldest.toInstant());
                })
                .optional()
                .orElse(new Queue(0, null));
    }

    /**
     * A deployment without a background job server has no {@code jobrunr_jobs} table (the tests are such a
     * deployment), and then there is simply no background work to report.
     */
    private static <T> T withoutJobTable(T empty, java.util.function.Supplier<T> query) {
        try {
            return query.get();
        } catch (org.springframework.jdbc.BadSqlGrammarException noSuchTable) {
            return empty;
        }
    }

    /** @param oldest when the longest-waiting record was published, null when nothing waits */
    record Queue(long waiting, @Nullable Instant oldest) {}
}
