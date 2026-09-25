package dev.leadlens.lead.internal;

import java.time.Instant;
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
     * @param limit how many rows to read; the caller asks for one more than it needs to detect the next page
     */
    List<LeadRow> page(
            UUID campaignId,
            @Nullable List<UUID> organizationIds,
            @Nullable String status,
            @Nullable Integer minScore,
            @Nullable Cursor cursor,
            int limit) {
        return jdbc.sql("""
                        select id, organization_id, score, status, first_seen_at
                          from lead
                         where campaign_id = :campaignId
                           and (:filtered = false or organization_id in (:organizationIds))
                           and (:status::text is null or status = :status)
                           and (:minScore::int is null or score >= :minScore)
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
                .param("hasCursor", cursor != null)
                .param("cursorScore", cursor == null ? 0 : cursor.score())
                .param("cursorId", cursor == null ? new UUID(0, 0) : cursor.id())
                .param("limit", limit)
                .query((rs, rowNum) -> new LeadRow(
                        rs.getObject("id", UUID.class),
                        rs.getObject("organization_id", UUID.class),
                        rs.getInt("score"),
                        rs.getString("status"),
                        rs.getObject("first_seen_at", java.time.OffsetDateTime.class)
                                .toInstant()))
                .list();
    }

    record LeadRow(UUID id, UUID organizationId, int score, String status, Instant firstSeenAt) {}

    /** Where the previous page stopped. */
    record Cursor(int score, UUID id) {}
}
