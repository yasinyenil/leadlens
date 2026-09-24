package dev.leadlens.organization.internal;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.collection.RawDocuments;
import dev.leadlens.extraction.OrganizationCandidate;
import dev.leadlens.extraction.OsmElementMapper;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Turns a stored OSM document into an organization (docs/02 data flow).
 *
 * <p>{@code @ApplicationModuleListener} ≈ a queue consumer: it runs after the publishing transaction commits, in its
 * own transaction, and the Modulith event registry keeps the event until this method succeeds. A crash in between
 * therefore replays it instead of losing the document.
 *
 * <p>The orchestration lives here rather than in {@code extraction}, which stays a pure mapper (ADR-0012).
 */
@Component
class RawDocumentListener {

    private static final Logger log = LoggerFactory.getLogger(RawDocumentListener.class);

    private final RawDocuments documents;
    private final OsmElementMapper mapper;
    private final OrganizationService organizations;

    RawDocumentListener(RawDocuments documents, OsmElementMapper mapper, OrganizationService organizations) {
        this.documents = documents;
        this.mapper = mapper;
        this.organizations = organizations;
    }

    @ApplicationModuleListener
    void on(RawDocumentStored event) {
        if (event.source() != SourceType.OSM) {
            return; // websites and job postings need the extraction pipeline of S1-06 to S1-08
        }

        Optional<RawDocuments.StoredDocument> document = documents.find(event.documentId());
        if (document.isEmpty()) {
            log.warn("Document {} disappeared before it could be processed", event.documentId());
            return;
        }

        Optional<OrganizationCandidate> candidate =
                mapper.map(event.documentId(), document.get().content());
        if (candidate.isEmpty()) {
            log.debug("OSM element {} has nothing to map", event.externalId());
            return;
        }

        organizations.upsert(candidate.get(), event.campaignId());
    }
}
