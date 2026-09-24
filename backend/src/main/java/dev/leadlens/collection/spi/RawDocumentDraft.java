package dev.leadlens.collection.spi;

import dev.leadlens.campaign.SourceType;
import org.jspecify.annotations.Nullable;

/**
 * One fetched document before it is stored. The store computes the hash and skips unchanged documents (docs/08).
 *
 * @param externalId stable id at the source, e.g. {@code node/123}, a Jobsuche refnr or a URL
 */
public record RawDocumentDraft(
        SourceType source, String externalId, @Nullable String url, String contentType, String content) {

    public static RawDocumentDraft json(SourceType source, String externalId, String content) {
        return new RawDocumentDraft(source, externalId, null, "application/json", content);
    }
}
