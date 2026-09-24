package dev.leadlens.collection.internal.web;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Limits of docs/08 §2. Configuration, not constants, so a tighter limit needs no release.
 *
 * @param enabled false stops new crawls from being queued at all; the automated tests switch it off so that no test
 *     can reach a real company website by accident
 * @param maxPages pages per domain and run, including the seed page
 * @param recrawlAfter a domain fetched more recently than this is skipped
 * @param minTextLength below this the page is assumed to need JavaScript; rendering it is icebox work
 */
@ConfigurationProperties("leadlens.crawler")
public record WebsiteCrawlProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("5") int maxPages,
        @DefaultValue("30d") Duration recrawlAfter,
        @DefaultValue("300") int minTextLength) {

    /** The seed page is one of the {@code maxPages}, so only the rest may be followed. */
    int maxFollowedLinks() {
        return Math.max(0, maxPages - 1);
    }
}
