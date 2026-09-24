package dev.leadlens.collection;

import dev.leadlens.campaign.SourceType;
import java.util.UUID;

/**
 * A new or changed document was stored (docs/02 data flow). Published after the transaction commits and persisted by
 * the Modulith event registry, so a crash between collection and extraction does not lose work.
 *
 * <p>The payload stays small on purpose: the content is fetched through {@link RawDocuments}.
 */
public record RawDocumentStored(UUID documentId, UUID campaignId, SourceType source, String externalId) {}
