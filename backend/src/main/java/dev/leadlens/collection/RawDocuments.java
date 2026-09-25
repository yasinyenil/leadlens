package dev.leadlens.collection;

import dev.leadlens.campaign.SourceType;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Read access to stored documents for the modules that process them. */
public interface RawDocuments {

    Optional<StoredDocument> find(UUID id);

    /**
     * @param content the raw payload as fetched; for OSM one element of the Overpass response
     * @param cleanText the readable text of an HTML page, null for structured sources (docs/07)
     */
    record StoredDocument(
            UUID id,
            SourceType source,
            String externalId,
            @Nullable String url,
            String contentType,
            String content,
            @Nullable String cleanText) {}
}
