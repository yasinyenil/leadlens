package dev.leadlens.organization.internal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Semantic search (docs/09 §6, S2-04). Thresholds are configuration because they depend on the embedding model, and
 * the right value shows only on real data.
 *
 * @param topK how many nearest organizations a query may add to the full-text hits
 * @param minSimilarity cosine similarity below which a neighbour is not a match (nomic-embed-text scores related
 *     company texts around 0.6 to 0.8)
 * @param similarLimit how many organizations {@code similarTo} and "similar companies" return
 */
@ConfigurationProperties("leadlens.search")
record SemanticSearchProperties(
        @DefaultValue("100") int topK,
        @DefaultValue("0.6") double minSimilarity,
        @DefaultValue("20") int similarLimit) {}
