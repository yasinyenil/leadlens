package dev.leadlens.collection.internal;

import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.shared.Uuids;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores raw documents and skips the ones that have not changed (docs/08): the unique key
 * {@code (source, external_id, content_hash)} means a re-run of an unchanged element inserts nothing, so the
 * extraction pipeline never sees it again.
 */
@Repository
public class RawDocumentStore {

    private final JdbcClient jdbc;
    private final MeterRegistry meters;

    RawDocumentStore(JdbcClient jdbc, MeterRegistry meters) {
        this.jdbc = jdbc;
        this.meters = meters;
    }

    /**
     * @return the id of the stored document, or empty when an identical one was already stored
     */
    public java.util.Optional<UUID> store(UUID sourceRunId, RawDocumentDraft draft) {
        return store(sourceRunId, draft, null);
    }

    /**
     * @param cleanText the readable main text of an HTML document (docs/09); null for structured sources, whose
     *     content is already the extraction input
     * @return the id of the stored document, or empty when an identical one was already stored
     */
    public java.util.Optional<UUID> store(
            UUID sourceRunId, RawDocumentDraft draft, @org.jspecify.annotations.Nullable String cleanText) {
        UUID id = Uuids.v7();
        int inserted = jdbc.sql("""
                        insert into raw_document (id, source_run_id, source, external_id, url, content_type,
                                                  content, clean_text, content_hash, fetched_at, processing_status)
                        values (:id, :runId, :source, :externalId, :url, :contentType,
                                :content, :cleanText, :hash, now(), 'PENDING')
                        on conflict (source, external_id, content_hash) do nothing
                        """)
                .param("id", id)
                .param("runId", sourceRunId)
                .param("source", draft.source().name())
                .param("externalId", draft.externalId())
                .param("url", draft.url())
                .param("contentType", draft.contentType())
                .param("content", draft.content())
                .param("cleanText", cleanText)
                .param("hash", sha256(draft.content()))
                .update();
        if (inserted == 0) {
            return java.util.Optional.empty();
        }
        // leadlens_documents_total{source} (S3-06): new or changed documents only, the unchanged ones are skipped
        meters.counter("leadlens.documents", "source", draft.source().name()).increment();
        return java.util.Optional.of(id);
    }

    static String sha256(String content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing from this JVM", e);
        }
    }
}
