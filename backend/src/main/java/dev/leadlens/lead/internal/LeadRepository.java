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
     * One page over {@code (score desc, id desc)}, by offset (S3-21). The list shows page numbers and a total, and
     * neither is something a keyset cursor can answer, so the page is taken by OFFSET instead. The order is the
     * full sort key including the id, so two leads with the same score keep a stable order between pages.
     *
     * @param organizationIds restricts the result to these organizations; null means no restriction
     * @param seenFrom only leads first seen on this day or later, as a calendar day in {@link LeadStatsRepository#ZONE}
     * @param seenTo only leads first seen on this day or earlier; the same day in both means exactly that day (S3-20)
     * @param offset how many rows to skip; 0 is the first page
     * @param limit how many rows to read
     */
    List<LeadRow> page(
            UUID campaignId,
            @Nullable List<UUID> organizationIds,
            @Nullable String status,
            @Nullable Integer minScore,
            @Nullable LocalDate seenFrom,
            @Nullable LocalDate seenTo,
            int offset,
            int limit) {
        return filtered("""
                        select id, organization_id, score, score_breakdown::text as breakdown, status, first_seen_at
                          from lead
                         where %s
                         order by score desc, id desc
                         offset :offset
                         limit :limit
                        """, campaignId, organizationIds, status, minScore, seenFrom, seenTo)
                .param("offset", offset)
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

    /** How many leads the same filters match, for the page count the list shows (S3-21). */
    long count(
            UUID campaignId,
            @Nullable List<UUID> organizationIds,
            @Nullable String status,
            @Nullable Integer minScore,
            @Nullable LocalDate seenFrom,
            @Nullable LocalDate seenTo) {
        return filtered(
                        "select count(*) from lead where %s",
                        campaignId, organizationIds, status, minScore, seenFrom, seenTo)
                .query(Long.class)
                .single();
    }

    /**
     * The one where clause both queries share, so a filter can never apply to the page but not to the count.
     *
     * @param sql the statement with a single {@code %s} where the conditions go
     */
    private JdbcClient.StatementSpec filtered(
            String sql,
            UUID campaignId,
            @Nullable List<UUID> organizationIds,
            @Nullable String status,
            @Nullable Integer minScore,
            @Nullable LocalDate seenFrom,
            @Nullable LocalDate seenTo) {
        return jdbc.sql(sql.formatted("""
                        campaign_id = :campaignId
                           and (:filtered = false or organization_id in (:organizationIds))
                           and (:status::text is null or status = :status)
                           and (:minScore::int is null or score >= :minScore)
                           and (:seenFrom::date is null
                                or (first_seen_at at time zone :zone)::date >= :seenFrom::date)
                           and (:seenTo::date is null
                                or (first_seen_at at time zone :zone)::date <= :seenTo::date)
                        """))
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
                .param("zone", LeadStatsRepository.ZONE);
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
}
