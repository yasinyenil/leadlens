package dev.leadlens.collection.internal.web;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.collection.internal.RawDocumentStore;
import dev.leadlens.collection.internal.SourceRunRepository;
import dev.leadlens.collection.spi.RawDocumentDraft;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the crawled pages and their run row.
 *
 * <p>A bean of its own rather than a method on {@link WebsiteCrawlJob}, for two reasons: the transaction must not
 * span the fetching (five pages at one request per five seconds), and Spring's {@code @Transactional} works through
 * a proxy, so a call from inside the same object would silently run without a transaction — the Java equivalent of
 * calling a decorated method via {@code this}.
 */
@Service
class WebsiteDocumentWriter {

    private final RawDocumentStore documents;
    private final SourceRunRepository runs;
    private final ApplicationEventPublisher events;

    WebsiteDocumentWriter(RawDocumentStore documents, SourceRunRepository runs, ApplicationEventPublisher events) {
        this.documents = documents;
        this.runs = runs;
        this.events = events;
    }

    /**
     * {@code REQUIRES_NEW} ≈ a nested {@code TransactionScope}: this crawl records itself independently of whatever
     * transaction the caller happens to be in.
     *
     * @return how many pages were new; an unchanged page is skipped by content hash, exactly as for OSM
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int store(UUID campaignId, List<CrawledPage> pages) {
        UUID runId = runs.start(campaignId, SourceType.WEBSITE, null);
        int stored = 0;
        for (CrawledPage page : pages) {
            String url = page.url().toString();
            RawDocumentDraft draft = new RawDocumentDraft(SourceType.WEBSITE, url, url, "text/html", page.html());
            Optional<UUID> documentId = documents.store(runId, draft, page.cleanText());
            if (documentId.isPresent()) {
                stored++;
                events.publishEvent(new RawDocumentStored(documentId.get(), campaignId, SourceType.WEBSITE, url));
            }
        }
        runs.finish(runId, "SUCCEEDED", pages.size(), stored, pages.size() - stored, null);
        return stored;
    }
}
