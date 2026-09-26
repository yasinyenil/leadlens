package dev.leadlens.shared.internal.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.Supplier;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authorization.AuthenticatedAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Who may read {@code /actuator/prometheus} (S3-06): Prometheus with the configured bearer token, or the logged-in
 * operator. Prometheus cannot log in to a session, and the metrics must not be public: host names in the HTTP
 * metrics tell which companies are being researched. ≈ an ASP.NET Core authorization policy with two requirements
 * combined by OR.
 */
final class MetricsScrapeAuthorization implements AuthorizationManager<RequestAuthorizationContext> {

    private static final String BEARER = "Bearer ";

    private final byte[] token;
    private final AuthorizationManager<RequestAuthorizationContext> session =
            AuthenticatedAuthorizationManager.authenticated();

    MetricsScrapeAuthorization(MetricsProperties properties) {
        this.token = properties.hasToken() ? properties.token().trim().getBytes(StandardCharsets.UTF_8) : null;
    }

    @Override
    public AuthorizationResult authorize(
            Supplier<? extends Authentication> authentication, RequestAuthorizationContext context) {
        String header = context.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
        if (token != null && header != null && header.startsWith(BEARER)) {
            byte[] presented = header.substring(BEARER.length()).trim().getBytes(StandardCharsets.UTF_8);
            // constant time, so the comparison does not leak how much of the token was right
            return new AuthorizationDecision(MessageDigest.isEqual(token, presented));
        }
        return session.authorize(authentication, context);
    }
}
