package dev.leadlens.shared.http;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Politeness settings of docs/08. Every limit is configuration, so tightening a source's rate needs no code change.
 *
 * @param contactEmail appears in the User-Agent so a site owner can reach the operator. Required: fetching fails
 *     without it, because an anonymous crawler is not defensible (docs/12)
 * @param userAgentTemplate {@code {contact}} is replaced by {@code contactEmail}
 * @param defaultDelay minimum pause between two requests to the same host
 * @param hostDelay per-host overrides, e.g. Jobsuche 1 req/s, Nominatim 1 req/s
 * @param maxRetries retries on 429 and 5xx, on top of the first attempt
 * @param maxRetryAfter a Retry-After longer than this is treated as "give up", not as a sleep
 * @param maxCrawlDelay a robots.txt Crawl-delay is honoured up to this much; beyond it we use this cap
 * @param robotsCacheTtl how long a parsed robots.txt is reused
 * @param hostReadTimeout per-host overrides of {@code readTimeout}. A client that gives up before the server is done
 *     is worse than a slow client: Overpass keeps computing the query we abandoned, holding one of the four slots it
 *     grants us, so the next query is refused with "the server is probably too busy" (S3-19). The rule is that this
 *     must exceed the timeout we ask the service for in the query itself
 * @param apiHosts hosts whose operator publishes them as an API with its own usage policy (ADR-0014). robots.txt is
 *     not consulted for them; the rate limit, retries and User-Agent still apply. Crawled websites never belong here
 */
@ConfigurationProperties("leadlens.http")
public record PoliteHttpProperties(
        @DefaultValue("") String contactEmail,
        @DefaultValue("LeadLensBot/1.0 (+mailto:{contact})") String userAgentTemplate,
        @DefaultValue("5s") Duration defaultDelay,
        @DefaultValue Map<String, Duration> hostDelay,
        @DefaultValue("3") int maxRetries,
        @DefaultValue("60s") Duration maxRetryAfter,
        @DefaultValue("30s") Duration maxCrawlDelay,
        @DefaultValue("24h") Duration robotsCacheTtl,
        @DefaultValue("10s") Duration connectTimeout,
        @DefaultValue("30s") Duration readTimeout,
        @DefaultValue Map<String, Duration> hostReadTimeout,
        @DefaultValue Set<String> apiHosts) {

    String userAgent() {
        if (contactEmail == null || contactEmail.isBlank()) {
            throw new IllegalStateException(
                    "LEADLENS_CRAWLER_CONTACT_EMAIL is not set. Every outbound request must carry a contact address "
                            + "so site owners can reach you (docs/08, docs/12).");
        }
        return userAgentTemplate.replace("{contact}", contactEmail);
    }

    boolean isApiHost(String host) {
        return apiHosts.contains(host);
    }

    Duration delayFor(String host) {
        return hostDelay.getOrDefault(host, defaultDelay);
    }

    Duration readTimeoutFor(String host) {
        return hostReadTimeout.getOrDefault(host, readTimeout);
    }
}
