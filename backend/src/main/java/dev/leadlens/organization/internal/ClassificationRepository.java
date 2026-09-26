package dev.leadlens.organization.internal;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@code organization_classification} and {@code organization_category} (docs/07, docs/09 §4). */
@Repository
class ClassificationRepository {

    private final JdbcClient jdbc;

    ClassificationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The state of one organization in one campaign, or empty when it has never been classified there. */
    Optional<State> find(UUID organizationId, UUID campaignId) {
        return jdbc.sql("""
                        select status, input_hash
                          from organization_classification
                         where organization_id = :organizationId and campaign_id = :campaignId
                        """)
                .param("organizationId", organizationId)
                .param("campaignId", campaignId)
                .query((rs, rowNum) -> new State(rs.getString("status"), rs.getString("input_hash")))
                .optional();
    }

    /**
     * Replaces the organization's categories within this campaign and records the outcome.
     *
     * @param categoryConfidence category id to confidence; empty means UNCLASSIFIED unless the status says otherwise
     * @param campaignCategoryIds every category of the campaign, so only this campaign's assignments are replaced
     */
    void save(
            UUID organizationId,
            UUID campaignId,
            Collection<UUID> campaignCategoryIds,
            Map<UUID, Double> categoryConfidence,
            String status,
            @Nullable String inputHash) {
        if (!campaignCategoryIds.isEmpty()) {
            jdbc.sql("""
                            delete from organization_category
                             where organization_id = :organizationId and category_id in (:categoryIds)
                            """)
                    .param("organizationId", organizationId)
                    .param("categoryIds", campaignCategoryIds)
                    .update();
        }
        categoryConfidence.forEach((categoryId, confidence) -> jdbc.sql("""
                        insert into organization_category (organization_id, category_id, confidence)
                        values (:organizationId, :categoryId, :confidence)
                        """)
                .param("organizationId", organizationId)
                .param("categoryId", categoryId)
                .param("confidence", confidence)
                .update());
        jdbc.sql("""
                        insert into organization_classification (organization_id, campaign_id, status, input_hash)
                        values (:organizationId, :campaignId, :status, :inputHash)
                        on conflict (organization_id, campaign_id) do update
                           set status = excluded.status, input_hash = excluded.input_hash, classified_at = now()
                        """)
                .param("organizationId", organizationId)
                .param("campaignId", campaignId)
                .param("status", status)
                .param("inputHash", inputHash)
                .update();
        // the category labels are part of the embedded text (S2-04)
        jdbc.sql("update organization set embedding_stale = true where id = :id and not embedding_stale")
                .param("id", organizationId)
                .update();
    }

    /** Sets the WZ division when it is still empty; a known division is never overwritten by a later guess. */
    boolean fillWzCode(UUID organizationId, String wzCode) {
        return jdbc.sql("update organization set wz_code = :wzCode where id = :id and wz_code is null")
                        .param("wzCode", wzCode)
                        .param("id", organizationId)
                        .update()
                > 0;
    }

    /** The newest job titles of an organization, which say more about what it does than most descriptions. */
    List<String> recentJobTitles(UUID organizationId, int limit) {
        return jdbc.sql("""
                        select title from signal
                         where organization_id = :organizationId and type = 'JOB_POSTING'
                         order by occurred_at desc
                         limit :limit
                        """)
                .param("organizationId", organizationId)
                .param("limit", limit)
                .query(String.class)
                .list();
    }

    /** The review queue of docs/10: organizations of a campaign that were classified and fit no category. */
    List<UnclassifiedRow> unclassified(UUID campaignId, int limit) {
        return jdbc.sql("""
                        select o.id, o.name, o.description,
                               (select l.city from location l where l.organization_id = o.id
                                 order by l.created_at limit 1) as city,
                               c.classified_at
                          from organization_classification c
                          join organization o on o.id = c.organization_id and o.merged_into is null
                         where c.campaign_id = :campaignId and c.status = 'UNCLASSIFIED'
                         order by c.classified_at desc
                         limit :limit
                        """)
                .param("campaignId", campaignId)
                .param("limit", limit)
                .query((rs, rowNum) -> new UnclassifiedRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("description"),
                        rs.getString("city"),
                        rs.getObject("classified_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    /**
     * The best category per organization among the given categories (those of one campaign), for the leads table.
     * The labels live with the campaign; this module only knows which category an organization is in.
     */
    Map<UUID, UUID> topCategories(Collection<UUID> categoryIds, Collection<UUID> organizationIds) {
        if (categoryIds.isEmpty() || organizationIds.isEmpty()) {
            return Map.of();
        }
        return jdbc
                .sql("""
                        select distinct on (organization_id) organization_id, category_id
                          from organization_category
                         where category_id in (:categoryIds) and organization_id in (:ids)
                         order by organization_id, confidence desc, category_id
                        """)
                .param("categoryIds", categoryIds)
                .param("ids", organizationIds)
                .query((rs, rowNum) ->
                        Map.entry(rs.getObject("organization_id", UUID.class), rs.getObject("category_id", UUID.class)))
                .list()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    /** Every category an organization is in, across campaigns, best first. */
    List<Assignment> assignmentsOf(UUID organizationId) {
        return jdbc.sql("""
                        select category_id, confidence
                          from organization_category
                         where organization_id = :organizationId
                         order by confidence desc
                        """)
                .param("organizationId", organizationId)
                .query((rs, rowNum) ->
                        new Assignment(rs.getObject("category_id", UUID.class), rs.getFloat("confidence")))
                .list();
    }

    record Assignment(UUID categoryId, float confidence) {}

    /** @param inputHash null for a manual assignment, which is never replaced by the model */
    record State(String status, @Nullable String inputHash) {}

    record UnclassifiedRow(
            UUID organizationId,
            String name,
            @Nullable String description,
            @Nullable String city,
            java.time.Instant classifiedAt) {}
}
