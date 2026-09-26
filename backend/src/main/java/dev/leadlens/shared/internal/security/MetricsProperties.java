package dev.leadlens.shared.internal.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code leadlens.metrics.*} (S3-06).
 *
 * @param token the bearer token Prometheus sends to {@code /actuator/prometheus}, {@code LEADLENS_METRICS_TOKEN}. Blank
 *     means only a logged-in session can read the metrics
 */
@ConfigurationProperties("leadlens.metrics")
record MetricsProperties(String token) {

    boolean hasToken() {
        return token != null && !token.isBlank();
    }
}
