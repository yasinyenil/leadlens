package dev.leadlens.shared.geo;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code leadlens.geocoding.*} (S2-09).
 *
 * @param endpoint Nominatim's base URL; a self-hosted instance (docs/13 icebox) only changes this
 * @param batchSize locations per job run; at 1 request/s a run takes at most this many seconds
 */
@ConfigurationProperties("leadlens.geocoding")
public record GeocodingProperties(
        @DefaultValue("https://nominatim.openstreetmap.org") URI endpoint,
        @DefaultValue("true") boolean enabled,
        @DefaultValue("100") int batchSize,
        @DefaultValue("90d") java.time.Duration retryMissesAfter) {}
