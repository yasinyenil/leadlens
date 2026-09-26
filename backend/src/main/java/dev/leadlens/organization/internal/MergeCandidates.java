package dev.leadlens.organization.internal;

import dev.leadlens.shared.Uuids;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Rule 5 of docs/09 §5: pairs that look like the same company but not certainly enough to merge by themselves
 * ({@code merge_candidate}, S2-05). A person decides in the review queue.
 */
@Repository
class MergeCandidates {

    /** docs/09 §5 rule 5: name similarity ≥ 0.7 and the same city. */
    static final double NAME_CITY_MIN_SIMILARITY = 0.7;
    /** docs/09 §5 rule 5: embedding cosine ≥ 0.92. */
    static final double EMBEDDING_MIN_SIMILARITY = 0.92;

    private final JdbcClient jdbc;

    MergeCandidates(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Finds organizations with a similar name in one of this organization's cities and proposes each pair once.
     * Called after every sighting; a pair already proposed, merged or kept apart is left alone.
     *
     * @return how many new pairs were proposed
     */
    int proposeByNameAndCity(UUID organizationId) {
        return jdbc.sql("""
                        insert into merge_candidate (id, organization_a, organization_b, rule, reason, similarity)
                        select gen_random_uuid(), least(me.id, other.id), greatest(me.id, other.id), 'NAME_CITY',
                               'Similar name (' || round(similarity(me.name_normalized, other.name_normalized)::numeric
                                   * 100) || ' %) in ' || initcap(lc.city),
                               similarity(me.name_normalized, other.name_normalized)
                          from organization me
                          join location lc on lc.organization_id = me.id and lc.city is not null
                          join location lo on lower(lo.city) = lower(lc.city) and lo.organization_id <> me.id
                          join organization other on other.id = lo.organization_id and other.merged_into is null
                         where me.id = :id and me.merged_into is null
                           and similarity(me.name_normalized, other.name_normalized) >= :minSimilarity
                           and (me.domain is null or other.domain is null or me.domain = other.domain)
                        on conflict (organization_a, organization_b) do nothing
                        """)
                .param("id", organizationId)
                .param("minSimilarity", NAME_CITY_MIN_SIMILARITY)
                .update();
    }

    /** Proposes a pair whose embeddings are nearly identical (rule 5, second half). */
    boolean proposeByEmbedding(UUID organizationId, UUID otherId, double similarity) {
        return jdbc.sql("""
                        insert into merge_candidate (id, organization_a, organization_b, rule, reason, similarity)
                        values (:id, least(:a, :b), greatest(:a, :b), 'EMBEDDING', :reason, :similarity)
                        on conflict (organization_a, organization_b) do nothing
                        """)
                        .param("id", Uuids.v7())
                        .param("a", organizationId)
                        .param("b", otherId)
                        .param("reason", "Nearly identical description (" + Math.round(similarity * 100) + " %)")
                        .param("similarity", similarity)
                        .update()
                > 0;
    }

    /** The open pairs whose organizations both still exist unmerged, oldest first. */
    List<Candidate> pending(int limit) {
        return jdbc.sql("""
                        select m.id, m.organization_a, m.organization_b, m.rule, m.reason, m.similarity, m.created_at
                          from merge_candidate m
                          join organization a on a.id = m.organization_a and a.merged_into is null
                          join organization b on b.id = m.organization_b and b.merged_into is null
                         where m.status = 'PENDING'
                         order by m.created_at
                         limit :limit
                        """)
                .param("limit", limit)
                .query((rs, rowNum) -> candidate(rs))
                .list();
    }

    Optional<Candidate> find(UUID id) {
        return jdbc.sql("""
                        select id, organization_a, organization_b, rule, reason, similarity, created_at, status
                          from merge_candidate where id = :id
                        """)
                .param("id", id)
                .query((rs, rowNum) -> candidate(rs))
                .optional();
    }

    /** @return false when the pair was already decided, so a double click cannot merge twice */
    boolean decide(UUID id, String status) {
        return jdbc.sql("""
                        update merge_candidate set status = :status, decided_at = now()
                         where id = :id and status = 'PENDING'
                        """).param("id", id).param("status", status).update() > 0;
    }

    /**
     * After a merge the merged organization's other open pairs point at a record that no longer stands on its own.
     * They are dropped; the survivor's next sighting or embedding proposes what still applies.
     */
    void dropPendingOf(UUID organizationId) {
        jdbc.sql("""
                        delete from merge_candidate
                         where status = 'PENDING' and (organization_a = :id or organization_b = :id)
                        """).param("id", organizationId).update();
    }

    private static Candidate candidate(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Candidate(
                rs.getObject("id", UUID.class),
                rs.getObject("organization_a", UUID.class),
                rs.getObject("organization_b", UUID.class),
                rs.getString("rule"),
                rs.getString("reason"),
                (Float) rs.getObject("similarity"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }

    record Candidate(
            UUID id,
            UUID organizationA,
            UUID organizationB,
            String rule,
            String reason,
            @Nullable Float similarity,
            Instant createdAt) {}
}
