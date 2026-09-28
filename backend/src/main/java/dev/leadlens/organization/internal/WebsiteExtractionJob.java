package dev.leadlens.organization.internal;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocuments;
import dev.leadlens.extraction.ExtractionResult;
import dev.leadlens.extraction.ImpressumExtractor;
import java.util.Optional;
import java.util.UUID;
import org.jobrunr.jobs.annotations.Job;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Reads one crawled page with the local model and turns it into an organization (S3-15).
 *
 * <p>This used to happen in {@code RawDocumentListener}, on the shared async executor and inside that listener's
 * transaction. One Impressum takes the better part of a minute on the owner's GPU, so eight of those threads held
 * eight pooled connections for a minute each: the web requests could not get a connection any more, and every other
 * listener — lead creation, classification, scoring — waited behind them in the same queue. As its own job it has its
 * own worker pool and its own short transaction.
 */
@Component
public class WebsiteExtractionJob {

    private static final Logger log = LoggerFactory.getLogger(WebsiteExtractionJob.class);

    /**
     * docs/02 gives the LLM extraction a concurrency of 1: only one model fits in 4 GB of VRAM, so parallel readings
     * do not finish any sooner — they only queue inside Ollama and hold their workers. The other workers stay free
     * for the crawls.
     */
    private static final java.util.concurrent.locks.ReentrantLock ONE_READING_AT_A_TIME =
            new java.util.concurrent.locks.ReentrantLock(true);

    private final RawDocuments documents;
    private final ImpressumExtractor impressum;
    private final OrganizationService organizations;

    WebsiteExtractionJob(RawDocuments documents, ImpressumExtractor impressum, OrganizationService organizations) {
        this.documents = documents;
        this.impressum = impressum;
        this.organizations = organizations;
    }

    /** The job body. Public and taking plain arguments because JobRunr serialises the call into the database. */
    @Job(name = "Read a legal notice")
    public void extract(UUID documentId, UUID campaignId) {
        Optional<RawDocuments.StoredDocument> found = documents.find(documentId);
        if (found.isEmpty()) {
            log.warn("Document {} disappeared before it could be read", documentId);
            return;
        }
        RawDocuments.StoredDocument document = found.get();
        Optional<ExtractionResult> result;
        ONE_READING_AT_A_TIME.lock();
        try {
            result = impressum.extract(documentId, document.url(), document.cleanText());
        } finally {
            ONE_READING_AT_A_TIME.unlock();
        }
        if (result.isEmpty()) {
            log.debug("No company could be read from {}", document.url());
            return;
        }
        if (!result.get().validationErrors().isEmpty()) {
            log.info(
                    "Dropped {} unverifiable field(s) from {}",
                    result.get().validationErrors().size(),
                    document.url());
        }
        organizations.upsert(result.get().candidate(), campaignId, SourceType.WEBSITE);
    }
}
