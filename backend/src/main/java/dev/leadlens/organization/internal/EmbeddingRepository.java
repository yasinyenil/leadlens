package dev.leadlens.organization.internal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The embedding column of {@code organization} and the kNN queries on its HNSW index (docs/07, docs/09 §6).
 *
 * <p>pgvector takes a vector as the text {@code [0.1,0.2,…]}; {@code <=>} is cosine distance, so similarity is
 * {@code 1 - distance}. Ordering by {@code <=>} with a LIMIT is what lets Postgres use the HNSW index.
 */
@Repository
class EmbeddingRepository {

    private final JdbcClient jdbc;

    EmbeddingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Something the embedded text is built from changed; the next EmbeddingJob run looks at it again. */
    void markStale(UUID organizationId) {
        jdbc.sql("update organization set embedding_stale = true where id = :id and not embedding_stale")
                .param("id", organizationId)
                .update();
    }

    /** Oldest changes first, so a backlog is worked off in order. */
    List<UUID> stale(int limit) {
        return jdbc.sql("""
                        select id from organization
                         where embedding_stale and merged_into is null
                         order by updated_at
                         limit :limit
                        """).param("limit", limit).query(UUID.class).list();
    }

    Optional<Source> source(UUID organizationId) {
        return jdbc.sql("select name, description, embedding_hash from organization where id = :id")
                .param("id", organizationId)
                .query((rs, rowNum) ->
                        new Source(rs.getString("name"), rs.getString("description"), rs.getString("embedding_hash")))
                .optional();
    }

    List<String> recentJobTitles(UUID organizationId, int limit) {
        return jdbc.sql("""
                        select title from signal
                         where organization_id = :id and type = 'JOB_POSTING'
                         order by occurred_at desc
                         limit :limit
                        """)
                .param("id", organizationId)
                .param("limit", limit)
                .query(String.class)
                .list();
    }

    List<UUID> categoryIds(UUID organizationId) {
        return jdbc.sql("select category_id from organization_category where organization_id = :id")
                .param("id", organizationId)
                .query(UUID.class)
                .list();
    }

    /** @param embedding null leaves the vector as it is and only clears the flag (the text did not change) */
    void save(UUID organizationId, float @Nullable [] embedding, String hash) {
        jdbc.sql("""
                        update organization
                           set embedding = coalesce(cast(:embedding as vector), embedding),
                               embedding_hash = :hash,
                               embedding_stale = false
                         where id = :id
                        """)
                .param("embedding", embedding == null ? null : literal(embedding))
                .param("hash", hash)
                .param("id", organizationId)
                .update();
    }

    /** The organizations most like this one, best first; itself and merged records excluded. */
    List<Neighbour> similarTo(UUID organizationId, int limit) {
        return jdbc.sql("""
                        select o.id, o.name,
                               (select l.city from location l where l.organization_id = o.id
                                 order by l.created_at limit 1) as city,
                               1 - (o.embedding <=> me.embedding) as similarity
                          from organization o, (select embedding from organization where id = :id) me
                         where o.id <> :id and o.merged_into is null
                           and o.embedding is not null and me.embedding is not null
                         order by o.embedding <=> me.embedding
                         limit :limit
                        """)
                .param("id", organizationId)
                .param("limit", limit)
                .query((rs, rowNum) -> new Neighbour(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("city"),
                        rs.getDouble("similarity")))
                .list();
    }

    /** The organizations closest to a query vector with at least {@code minSimilarity}, best first. */
    List<UUID> nearest(float[] query, int limit, double minSimilarity) {
        return jdbc.sql("""
                        select id from (
                            select id, embedding <=> cast(:query as vector) as distance
                              from organization
                             where embedding is not null and merged_into is null
                             order by embedding <=> cast(:query as vector)
                             limit :limit) nearest
                         where distance <= :maxDistance
                         order by distance
                        """)
                .param("query", literal(query))
                .param("limit", limit)
                .param("maxDistance", 1 - minSimilarity)
                .query(UUID.class)
                .list();
    }

    private static String literal(float[] vector) {
        StringBuilder text = new StringBuilder(vector.length * 10).append('[');
        for (int i = 0; i < vector.length; i++) {
            text.append(i == 0 ? "" : ",").append(vector[i]);
        }
        return text.append(']').toString();
    }

    record Source(
            String name,
            @Nullable String description,
            @Nullable String embeddingHash) {}

    record Neighbour(
            UUID organizationId, String name, @Nullable String city, double similarity) {}
}
