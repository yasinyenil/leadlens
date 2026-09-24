package dev.leadlens.collection.internal.osm;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param endpoint Overpass instance. Configurable so a heavy run can use a mirror or a self-hosted instance instead of
 *     the public one (docs/08 fair use)
 * @param maxElements a guard against a query that accidentally matches half of Germany
 */
@ConfigurationProperties("leadlens.overpass")
record OverpassProperties(
        @DefaultValue("https://overpass-api.de/api/interpreter")
        String endpoint,

        @DefaultValue("50000") int maxElements) {}
