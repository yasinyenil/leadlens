package dev.leadlens.collection.internal.web;

import java.net.URI;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * How a claimed domain reaches a worker. Separated from the service so the crawl can be tested, and can run at all,
 * without a background job server (ADR-0003).
 */
interface CrawlDispatcher {

    void dispatch(@Nullable UUID organizationId, UUID campaignId, String domain, URI seed);
}
