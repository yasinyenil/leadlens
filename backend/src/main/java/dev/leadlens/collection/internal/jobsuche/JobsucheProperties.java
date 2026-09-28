package dev.leadlens.collection.internal.jobsuche;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The Bundesagentur für Arbeit Jobsuche API (docs/08 §3).
 *
 * @param endpoint the jobs search resource; v4 was withdrawn and answers 403 since 2026 (S3-14)
 * @param apiKey the public client key the BA documents for this API; not a secret
 * @param pageSize postings per request; 100 is the documented maximum
 * @param maxPages per search term, so one broad term cannot page through the whole country
 * @param maxTerms search terms per run; every term is its own series of requests at 1 req/s
 * @param publishedWithinDays only postings this fresh count as a signal of current demand
 */
@ConfigurationProperties("leadlens.jobsuche")
record JobsucheProperties(
        @DefaultValue("https://rest.arbeitsagentur.de/jobboerse/jobsuche-service/pc/v6/jobs")
        String endpoint,

        @DefaultValue("jobboerse-jobsuche") String apiKey,
        @DefaultValue("100") int pageSize,
        @DefaultValue("5") int maxPages,
        @DefaultValue("10") int maxTerms,
        @DefaultValue("30") int publishedWithinDays) {}
