package dev.leadlens.shared.internal.security;

import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * Session-based single-user security (ADR-0009). ≈ cookie authentication in ASP.NET Core with an antiforgery token.
 *
 * <p>No CORS and no JWT: the SPA is served from the same origin through the dev proxy or nginx.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({AdminUserProperties.class, MetricsProperties.class, LoginProperties.class})
class SecurityConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfiguration.class);

    /** $2a$, $2b$ or $2y$ (htpasswd), a two-digit cost, then 53 characters of salt and hash. */
    private static final Pattern BCRYPT_HASH = Pattern.compile("^\\$2[aby]\\$\\d{2}\\$[./A-Za-z0-9]{53}$");

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http, SecurityContextRepository contextRepository, MetricsProperties metrics)
            throws Exception {
        return http.authorizeHttpRequests(requests -> requests
                        // liveness/readiness for Docker and Prometheus' own scrape target check
                        .requestMatchers("/actuator/health", "/actuator/health/**")
                        .permitAll()
                        // Prometheus with its bearer token, or the logged-in operator (S3-06)
                        .requestMatchers("/actuator/prometheus")
                        .access(new MetricsScrapeAuthorization(metrics))
                        .requestMatchers("/api/v1/auth/login")
                        .permitAll()
                        .anyRequest()
                        .authenticated())
                // The SPA reads the XSRF-TOKEN cookie and echoes it as X-XSRF-TOKEN, so the cookie must be readable
                // by JavaScript and must not be XOR-encoded.
                .csrf(csrf -> csrf.csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
                .addFilterAfter(new CsrfCookieFilter(), CsrfFilter.class)
                .securityContext(context -> context.securityContextRepository(contextRepository))
                // No saved-request cache: this is an API, the SPA decides where to go after login. It also stops
                // anonymous 401s from creating a session.
                .requestCache(RequestCacheConfigurer::disable)
                // An API answers 401; the Angular router decides where to send the user (S0-03 interceptor).
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint((request, response, denied) -> {
                    ProblemDetail problem =
                            ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Authentication required");
                    response.setStatus(HttpStatus.UNAUTHORIZED.value());
                    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                    response.getWriter()
                            .write("{\"type\":\"about:blank\",\"title\":\"Unauthorized\",\"status\":401,\"detail\":\""
                                    + problem.getDetail() + "\"}");
                }))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable) // handled by AuthController
                .build();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    @Bean
    UserDetailsService userDetailsService(AdminUserProperties properties, PasswordEncoder passwordEncoder) {
        if (!properties.hasPasswordHash() && properties.requirePasswordHash()) {
            // A container's log is readable by everyone with `docker logs`: a generated password there is a leak.
            throw new IllegalStateException(
                    "LEADLENS_ADMIN_PASSWORD_HASH is not set. Set it in .env to the bcrypt hash "
                            + "of the admin password (docs/05-dev-environment.md); this profile does not generate one.");
        }
        if (properties.hasPasswordHash()
                && !BCRYPT_HASH.matcher(properties.passwordHash()).matches()) {
            // A malformed hash never matches any password, so the operator would be locked out without a clue.
            throw new IllegalStateException(
                    "LEADLENS_ADMIN_PASSWORD_HASH is not a bcrypt hash (60 characters, starting "
                            + "with $2a$, $2b$ or $2y$, no quotes)");
        }
        String passwordHash = properties.hasPasswordHash()
                ? properties.passwordHash()
                : generateAndLogTemporaryPassword(properties.username(), passwordEncoder);

        return new InMemoryUserDetailsManager(User.withUsername(properties.username())
                .password(passwordHash)
                .roles("ADMIN")
                .build());
    }

    @Bean
    AuthenticationManager authenticationManager(
            UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    /** Keeps a fresh checkout runnable, the way Spring Boot's generated password does. */
    private static String generateAndLogTemporaryPassword(String username, PasswordEncoder passwordEncoder) {
        String password = UUID.randomUUID().toString();
        log.warn("""

                Using a generated password for user '{}': {}

                LEADLENS_ADMIN_PASSWORD_HASH is not set. Set it in .env for a stable login \
                (see docs/05-dev-environment.md).
                """, username, password);
        return passwordEncoder.encode(password);
    }
}
