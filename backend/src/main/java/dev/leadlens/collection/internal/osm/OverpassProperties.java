package dev.leadlens.collection.internal.osm;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param endpoint Overpass instance. Configurable so a heavy run can use a mirror or a self-hosted instance instead of
 *     the public one (docs/08 fair use). {@code /api/status} of the same instance is asked for a free slot.
 * @param maxElements a guard against a query that accidentally matches half of Germany
 * @param maxSlotWait how long a run waits for a busy instance to free a slot before asking anyway (S3-14)
 */
@ConfigurationProperties("leadlens.overpass")
record OverpassProperties(
        @DefaultValue("https://overpass-api.de/api/interpreter")
        String endpoint,

        @DefaultValue("50000") int maxElements,
        @DefaultValue("120s") Duration maxSlotWait) {}
