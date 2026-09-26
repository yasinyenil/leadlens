package dev.leadlens.collection.internal.web;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.jobrunr.jobs.annotations.Job;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** One crawl of one domain: fetch the pages, store them, and close the ledger entry either way. */
@Component
public class WebsiteCrawlJob {

    private static final Logger log = LoggerFactory.getLogger(WebsiteCrawlJob.class);

    private final WebsiteCrawler crawler;
    private final WebsiteDocumentWriter writer;
    private final CrawledDomainRepository domains;

    WebsiteCrawlJob(WebsiteCrawler crawler, WebsiteDocumentWriter writer, CrawledDomainRepository domains) {
        this.crawler = crawler;
        this.writer = writer;
        this.domains = domains;
    }

    /** The job body. Public and taking plain arguments because JobRunr serialises the call into the database. */
    @Job(name = "Crawl website %2$s")
    public void crawl(@Nullable UUID organizationId, UUID campaignId, String domain, String seedUrl) {
        List<CrawledPage> pages;
        try {
            pages = crawler.crawl(URI.create(seedUrl));
        } catch (RuntimeException e) {
            log.warn("Crawl of {} failed: {}", domain, e.getMessage());
            domains.finish(domain, "FAILED", 0, e.getMessage());
            return;
        }
        if (pages.isEmpty()) {
            // Not an error: robots.txt may simply forbid us, and then we must not come back tomorrow either.
            domains.finish(domain, "SUCCEEDED", 0, "no page could be fetched");
            return;
        }
        int stored = writer.store(campaignId, pages);
        domains.finish(domain, "SUCCEEDED", stored, null);
        log.info(
                "Website {} for {}: {} of {} pages new",
                domain,
                organizationId == null ? "a discovered website" : "organization " + organizationId,
                stored,
                pages.size());
    }
}
