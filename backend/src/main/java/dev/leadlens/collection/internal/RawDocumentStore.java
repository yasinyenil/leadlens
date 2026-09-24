package dev.leadlens.collection.internal;

import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.shared.Uuids;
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
class RawDocumentStore {

    private final JdbcClient jdbc;

    RawDocumentStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @return true when the document was new, false when an identical one was already stored
     */
    boolean store(UUID sourceRunId, RawDocumentDraft draft) {
        int inserted = jdbc.sql("""
                        insert into raw_document (id, source_run_id, source, external_id, url, content_type,
                                                  content, content_hash, fetched_at, processing_status)
                        values (:id, :runId, :source, :externalId, :url, :contentType,
                                :content, :hash, now(), 'PENDING')
                        on conflict (source, external_id, content_hash) do nothing
                        """)
                .param("id", Uuids.v7())
                .param("runId", sourceRunId)
                .param("source", draft.source().name())
                .param("externalId", draft.externalId())
                .param("url", draft.url())
                .param("contentType", draft.contentType())
                .param("content", draft.content())
                .param("hash", sha256(draft.content()))
                .update();
        return inserted > 0;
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
