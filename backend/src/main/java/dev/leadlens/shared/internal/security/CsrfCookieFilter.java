package dev.leadlens.shared.internal.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Since Spring Security 6 the CSRF token is loaded lazily, so {@code CookieCsrfTokenRepository} only writes the
 * XSRF-TOKEN cookie once something actually reads the token. A SPA needs that cookie *before* its first mutation —
 * login itself is a POST — so this filter renders the token on every request.
 *
 * <p>This is the `CsrfCookieFilter` pattern from the Spring Security documentation.
 */
class CsrfCookieFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        if (token != null) {
            token.getToken(); // materialises the token, which makes the repository set the cookie
        }
        chain.doFilter(request, response);
    }
}
