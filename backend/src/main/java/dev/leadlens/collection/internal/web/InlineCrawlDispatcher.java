package dev.leadlens.collection.internal.web;

import java.net.URI;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Fallback for tests and for any deployment that runs without a background job server: the crawl happens on the
 * calling thread. Correct, just slow — and better than silently enqueuing work nothing will ever execute.
 */
@Component
@ConditionalOnProperty(name = "jobrunr.background-job-server.enabled", havingValue = "false")
class InlineCrawlDispatcher implements CrawlDispatcher {

    private final WebsiteCrawlJob job;

    InlineCrawlDispatcher(WebsiteCrawlJob job) {
        this.job = job;
    }

    @Override
    public void dispatch(@Nullable UUID organizationId, UUID campaignId, String domain, URI seed) {
        job.crawl(organizationId, campaignId, domain, seed.toString());
    }
}
