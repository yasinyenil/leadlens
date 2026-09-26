package dev.leadlens.collection;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Asks for a company website to be crawled (docs/08 §2). Called by {@code organization} when a sighting brings a
 * website we have not seen recently; the crawl itself runs in the background, so the caller never waits.
 *
 * <p>A direct call rather than an event, because {@code collection} must not depend on {@code organization}: the
 * dependency already runs the other way (ADR-0012).
 */
public interface WebsiteCrawls {

    /**
     * @param organizationId the organization whose website this is, or null when a discovery source (Google Places,
     *     S3-10) found the website before any organization exists; the Impressum then creates it
     * @param websiteUrl the seed URL as the source gave it; a URL we have crawled within the re-crawl window is
     *     ignored, so calling this on every sighting is safe
     */
    void enqueue(@Nullable UUID organizationId, UUID campaignId, String websiteUrl);
}
