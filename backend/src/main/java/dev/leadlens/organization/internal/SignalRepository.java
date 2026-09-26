package dev.leadlens.organization.internal;

import dev.leadlens.shared.Uuids;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The {@code signal} table (docs/07). SQL rather than JPA: an append-mostly table with one upsert. */
@Repository
class SignalRepository {

    private final JdbcClient jdbc;

    SignalRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Records a signal, or refreshes it when the source has it already under the same external id: a re-run sees the
     * same posting again, and the (type, external_id) key keeps it one signal.
     *
     * @param payloadJson small JSON object with source-specific details
     * @return the id of a newly created signal, or empty when it was already known
     */
    Optional<UUID> upsert(
            UUID organizationId,
            String type,
            String title,
            @Nullable String url,
            Instant occurredAt,
            String payloadJson,
            String externalId) {
        UUID id = Uuids.v7();
        // xmax = 0 only for a row this statement inserted; an updated row carries the updating transaction's id
        Boolean inserted = jdbc.sql("""
                        insert into signal (id, organization_id, type, title, url, occurred_at, payload, external_id)
                        values (:id, :organizationId, :type, :title, :url, :occurredAt, :payload::jsonb, :externalId)
                        on conflict (type, external_id) do update
                           set title = excluded.title,
                               url = excluded.url,
                               occurred_at = excluded.occurred_at,
                               payload = excluded.payload
                        returning (xmax = 0)
                        """)
                .param("id", id)
                .param("organizationId", organizationId)
                .param("type", type)
                .param("title", title)
                .param("url", url)
                .param("occurredAt", java.sql.Timestamp.from(occurredAt))
                .param("payload", payloadJson)
                .param("externalId", externalId)
                .query(Boolean.class)
                .single();
        return Boolean.TRUE.equals(inserted) ? Optional.of(id) : Optional.empty();
    }
}
