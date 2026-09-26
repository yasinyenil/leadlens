package dev.leadlens.collection.internal.places;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Google Places API (New), Text Search (docs/08 §8, ADR-0008, S3-10). Optional: without a key the source fails with a
 * message saying so, and nothing is sent to Google.
 *
 * @param apiKey {@code GOOGLE_PLACES_API_KEY}; keep a daily quota cap on it in the Cloud Console (ADR-0008)
 * @param endpoint the Text Search resource
 * @param maxRequests requests per run, across all terms and pages: the cost guard on our side of the quota cap
 * @param maxPagesPerTerm Text Search returns at most 3 pages of 20
 * @param maxTerms search terms per run
 */
@ConfigurationProperties("leadlens.places")
record PlacesProperties(
        @DefaultValue("") String apiKey,

        @DefaultValue("https://places.googleapis.com/v1/places:searchText")
        String endpoint,

        @DefaultValue("30") int maxRequests,
        @DefaultValue("3") int maxPagesPerTerm,
        @DefaultValue("10") int maxTerms) {

    boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }
}
