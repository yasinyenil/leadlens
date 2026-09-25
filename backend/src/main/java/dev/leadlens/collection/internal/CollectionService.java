package dev.leadlens.collection.internal;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.collection.spi.CampaignRunContext;
import dev.leadlens.collection.spi.RawDocumentDraft;
import dev.leadlens.collection.spi.SourceConnector;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Runs one connector and records the result (docs/02 data flow). A failing source must not take the run down: it is
 * recorded as FAILED and the other sources continue (docs/08 §3).
 */
@Service
class CollectionService {

    private static final Logger log = LoggerFactory.getLogger(CollectionService.class);

    private final Map<SourceType, SourceConnector> connectors;
    private final RawDocumentStore documents;
    private final SourceRunRepository runs;
    private final ApplicationEventPublisher events;

    CollectionService(
            List<SourceConnector> connectors,
            RawDocumentStore documents,
            SourceRunRepository runs,
            ApplicationEventPublisher events) {
        this.connectors = connectors.stream().collect(java.util.stream.Collectors.toMap(SourceConnector::type, c -> c));
        this.documents = documents;
        this.runs = runs;
        this.events = events;
    }

    /** Whether a connector for this source exists yet. */
    boolean supports(SourceType source) {
        return connectors.containsKey(source);
    }

    /**
     * Collects from one source.
     *
     * <p>{@code REQUIRES_NEW} ≈ a nested {@code TransactionScope}: the run row and its documents commit on their own,
     * so one failing source does not roll back what the others already stored.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public CollectionResult collect(SourceType source, CampaignRunContext context) {
        return collect(source, context, null);
    }

    /** @param campaignRunId the run this belongs to, or null when a source is collected on its own */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public CollectionResult collect(SourceType source, CampaignRunContext context, @Nullable UUID campaignRunId) {
        SourceConnector connector = connectors.get(source);
        if (connector == null) {
            throw new IllegalArgumentException("No connector for source " + source);
        }

        UUID runId = runs.start(context.campaignId(), source, campaignRunId);
        int fetched = 0;
        int stored = 0;
        try (Stream<RawDocumentDraft> drafts = connector.fetch(context)) {
            for (RawDocumentDraft draft : (Iterable<RawDocumentDraft>) drafts::iterator) {
                fetched++;
                java.util.Optional<UUID> documentId = documents.store(runId, draft);
                if (documentId.isPresent()) {
                    stored++;
                    // Published here, delivered after commit by the Modulith event registry (docs/02 outbox).
                    events.publishEvent(
                            new RawDocumentStored(documentId.get(), context.campaignId(), source, draft.externalId()));
                }
            }
        } catch (RuntimeException e) {
            // docs/08 §3: a failing source is recorded and the other sources continue. Rethrowing here would roll
            // back this REQUIRES_NEW transaction, taking the FAILED row with it.
            log.warn("Collection from {} failed for campaign {}: {}", source, context.campaignId(), e.getMessage());
            runs.finish(runId, "FAILED", fetched, stored, fetched - stored, e.getMessage());
            return new CollectionResult(
                    runId, CollectionStatus.FAILED, fetched, stored, fetched - stored, e.getMessage());
        }

        int unchanged = fetched - stored;
        runs.finish(runId, "SUCCEEDED", fetched, stored, unchanged, null);
        log.info("{}: {} elements, {} new, {} unchanged", source, fetched, stored, unchanged);
        return new CollectionResult(runId, CollectionStatus.SUCCEEDED, fetched, stored, unchanged, null);
    }

    enum CollectionStatus {
        SUCCEEDED,
        FAILED
    }

    /** @param error the failure message when {@code status} is FAILED, so the dashboard can show it (risk R4) */
    record CollectionResult(
            UUID sourceRunId,
            CollectionStatus status,
            int fetched,
            int stored,
            int unchanged,
            @Nullable String error) {}
}
