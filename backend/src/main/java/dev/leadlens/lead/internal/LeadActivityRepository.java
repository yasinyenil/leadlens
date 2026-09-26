package dev.leadlens.lead.internal;

import dev.leadlens.shared.Uuids;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** A lead's status and history (S3-01): {@code lead.status} and {@code lead_activity}. */
@Repository
class LeadActivityRepository {

    private final JdbcClient jdbc;

    LeadActivityRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @param lock take the row lock, so two status changes at once cannot both log "from" the same status */
    Optional<LeadRef> find(UUID leadId, boolean lock) {
        return jdbc.sql("""
                        select id, campaign_id, organization_id, status, score, score_breakdown::text as breakdown
                          from lead where id = :id
                        """ + (lock ? " for update" : ""))
                .param("id", leadId)
                .query((rs, n) -> new LeadRef(
                        rs.getObject("id", UUID.class),
                        rs.getObject("campaign_id", UUID.class),
                        rs.getObject("organization_id", UUID.class),
                        rs.getString("status"),
                        rs.getInt("score"),
                        rs.getString("breakdown")))
                .optional();
    }

    List<LeadRef> ofOrganization(UUID organizationId) {
        return jdbc.sql("""
                        select id, campaign_id, organization_id, status, score, score_breakdown::text as breakdown
                          from lead where organization_id = :id
                         order by first_seen_at
                        """)
                .param("id", organizationId)
                .query((rs, n) -> new LeadRef(
                        rs.getObject("id", UUID.class),
                        rs.getObject("campaign_id", UUID.class),
                        rs.getObject("organization_id", UUID.class),
                        rs.getString("status"),
                        rs.getInt("score"),
                        rs.getString("breakdown")))
                .list();
    }

    void setStatus(UUID leadId, String status) {
        jdbc.sql("update lead set status = :status where id = :id")
                .param("status", status)
                .param("id", leadId)
                .update();
    }

    Activity add(UUID leadId, String type, @Nullable String body, @Nullable String author) {
        UUID id = Uuids.v7();
        Instant createdAt = jdbc.sql("""
                        insert into lead_activity (id, lead_id, type, body, created_by)
                        values (:id, :leadId, :type, :body, :author)
                        returning created_at
                        """)
                .param("id", id)
                .param("leadId", leadId)
                .param("type", type)
                .param("body", body)
                .param("author", author)
                .query(OffsetDateTime.class)
                .single()
                .toInstant();
        return new Activity(id, type, body, author, createdAt);
    }

    /** Newest first; the ids are UUIDv7, so they break ties within one transaction in insertion order. */
    List<Activity> of(UUID leadId) {
        return jdbc.sql("""
                        select id, type, body, created_by, created_at from lead_activity
                         where lead_id = :leadId
                         order by created_at desc, id desc
                        """)
                .param("leadId", leadId)
                .query((rs, n) -> new Activity(
                        rs.getObject("id", UUID.class),
                        rs.getString("type"),
                        rs.getString("body"),
                        rs.getString("created_by"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    record LeadRef(UUID id, UUID campaignId, UUID organizationId, String status, int score, String breakdownJson) {}

    record Activity(
            UUID id,
            String type,
            @Nullable String body,
            @Nullable String author,
            Instant createdAt) {}
}
