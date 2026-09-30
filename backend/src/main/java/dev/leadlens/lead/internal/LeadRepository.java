package dev.leadlens.lead.internal;

import dev.leadlens.shared.Uuids;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The {@code lead} rows of one campaign, in score order (docs/10). */
@Repository
class LeadRepository {

    private final JdbcClient jdbc;

    LeadRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Cursor pagination over {@code (score desc, id desc)}. The row comparison is what makes it a real cursor: it
     * uses the index and cannot skip or repeat a row when another lead is scored between two pages, which an
     * OFFSET would.
     *
     * @param organizationIds restricts the result to these organizations; null means no restriction
     * @param seenFrom only leads first seen on this day or later, as a calendar day in {@link LeadStatsRepository#ZONE}
     * @param seenTo only leads first seen on this day or earlier; the same day in both means exactly that day (S3-20)
     * @param limit how many rows to read; the caller asks for one more than it needs to detect the next page
     */
    List<LeadRow> page(
            UUID campaignId,
            @Nullable List<UUID> organizationIds,
            @Nullable String status,
            @Nullable Integer minScore,
            @Nullable LocalDate seenFrom,
            @Nullable LocalDate seenTo,
            @Nullable Cursor cursor,
            int limit) {
        return jdbc.sql("""
                        select id, organization_id, score, score_breakdown::text as breakdown, status, first_seen_at
                          from lead
                         where campaign_id = :campaignId
                           and (:filtered = false or organization_id in (:organizationIds))
                           and (:status::text is null or status = :status)
                           and (:minScore::int is null or score >= :minScore)
                           and (:seenFrom::date is null
                                or (first_seen_at at time zone :zone)::date >= :seenFrom::date)
                           and (:seenTo::date is null
                                or (first_seen_at at time zone :zone)::date <= :seenTo::date)
                           and (:hasCursor = false or (score, id) < (:cursorScore, :cursorId))
                         order by score desc, id desc
                         limit :limit
                        """)
                .param("campaignId", campaignId)
                .param("filtered", organizationIds != null)
                .param(
                        "organizationIds",
                        organizationIds == null || organizationIds.isEmpty()
                                ? List.of(new UUID(0, 0))
                                : organizationIds)
                .param("status", status)
                .param("minScore", minScore)
                .param("seenFrom", seenFrom)
                .param("seenTo", seenTo)
                // The same zone as the dashboard's chart, so "30 September" means the same day on both screens.
                .param("zone", LeadStatsRepository.ZONE)
                .param("hasCursor", cursor != null)
                .param("cursorScore", cursor == null ? 0 : cursor.score())
                .param("cursorId", cursor == null ? new UUID(0, 0) : cursor.id())
                .param("limit", limit)
                .query((rs, rowNum) -> new LeadRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("organization_id", UUID.class),
                        rs.getInt("score"),
                        rs.getString("breakdown"),
                        rs.getString("status"),
                        rs.getObject("first_seen_at", java.time.OffsetDateTime.class)
                                .toInstant()))
                .list();
    }

    /**
     * Stores a score, creating the lead when the score arrives before {@link LeadCreator} (both listen to the same
     * sighting, in no fixed order). A score read earlier than the stored one is dropped, so events that overtake each
     * other cannot put an old score back.
     *
     * @return false when a newer score was already stored
     */
    boolean saveScore(UUID campaignId, UUID organizationId, int score, String breakdownJson, Instant scoredAt) {
        return jdbc.sql("""
                        insert into lead (id, campaign_id, organization_id, score, score_breakdown,
                                          first_seen_at, last_scored_at)
                        values (:id, :campaignId, :organizationId, :score, cast(:breakdown as jsonb), now(), :scoredAt)
                        on conflict (campaign_id, organization_id) do update
                           set score = excluded.score,
                               score_breakdown = excluded.score_breakdown,
                               last_scored_at = excluded.last_scored_at
                         where lead.last_scored_at <= excluded.last_scored_at
                        """)
                        .param("id", Uuids.v7())
                        .param("campaignId", campaignId)
                        .param("organizationId", organizationId)
                        .param("score", score)
                        .param("breakdown", breakdownJson)
                        .param("scoredAt", java.sql.Timestamp.from(scoredAt))
                        .update()
                > 0;
    }

    /** The organizations with a lead in this campaign, for the nightly rescoring. */
    List<UUID> organizationsOf(UUID campaignId) {
        return jdbc.sql("select organization_id from lead where campaign_id = :campaignId")
                .param("campaignId", campaignId)
                .query(UUID.class)
                .list();
    }

    /** The campaigns an organization is a lead in. */
    List<UUID> campaignsOf(UUID organizationId) {
        return jdbc.sql("select campaign_id from lead where organization_id = :organizationId")
                .param("organizationId", organizationId)
                .query(UUID.class)
                .list();
    }

    /** @param breakdownJson {@code score_breakdown} as stored: a JSON array of components, {@code {}} before S2-06 */
    record LeadRow(UUID id, UUID organizationId, int score, String breakdownJson, String status, Instant firstSeenAt) {}

    /** Where the previous page stopped. */
    record Cursor(int score, UUID id) {}
}
