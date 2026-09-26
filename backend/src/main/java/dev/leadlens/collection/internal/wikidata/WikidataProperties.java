package dev.leadlens.collection.internal.wikidata;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The Wikidata Query Service (docs/08 §7, S3-09).
 *
 * @param endpoint the SPARQL endpoint
 * @param maxResults companies per run; Wikidata knows the larger companies, so a region rarely has more
 * @param maxTerms search terms per query, so the filter stays small enough for the service's 60 s limit
 */
@ConfigurationProperties("leadlens.wikidata")
record WikidataProperties(
        @DefaultValue("https://query.wikidata.org/sparql") String endpoint,
        @DefaultValue("500") int maxResults,
        @DefaultValue("10") int maxTerms) {}
