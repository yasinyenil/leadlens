package dev.leadlens.shared.internal.security;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Session endpoints of docs/10: {@code POST /auth/login}, {@code POST /auth/logout}, {@code GET /auth/me}. */
@RestController
@RequestMapping("/api/v1/auth")
@Validated
class AuthController {

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository contextRepository;
    private final LoginAttemptLimiter attempts;

    AuthController(
            AuthenticationManager authenticationManager,
            SecurityContextRepository contextRepository,
            LoginAttemptLimiter attempts) {
        this.authenticationManager = authenticationManager;
        this.contextRepository = contextRepository;
        this.attempts = attempts;
    }

    @PostMapping("/login")
    @Operation(summary = "Starts a session. Returns 401 for wrong credentials and 429 after too many failed attempts.")
    CurrentUser login(
            @RequestBody @Validated LoginRequest request, HttpServletRequest http, HttpServletResponse response) {
        // The client address is the browser's, not nginx's: server.forward-headers-strategy=native reads
        // X-Forwarded-For from the trusted proxy (≈ ForwardedHeadersMiddleware).
        String client = http.getRemoteAddr();
        attempts.checkAllowed(client, request.username());
        // Bad credentials bubble up as AuthenticationException and are translated to 401 (see GlobalErrorHandler).
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(request.username(), request.password()));
        } catch (AuthenticationException failed) {
            attempts.recordFailure(client, request.username());
            throw failed;
        }
        attempts.recordSuccess(client, request.username());

        // A new session id after login prevents session fixation.
        HttpSession existing = http.getSession(false);
        if (existing != null) {
            existing.invalidate();
        }
        http.getSession(true);

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, http, response);

        return CurrentUser.of(authentication);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Ends the session.")
    void logout(HttpServletRequest http) {
        HttpSession session = http.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    @GetMapping("/me")
    @Operation(summary = "The signed-in operator. Returns 401 when there is no session.")
    CurrentUser me(Authentication authentication) {
        return CurrentUser.of(authentication);
    }

    record LoginRequest(@NotBlank String username, @NotBlank String password) {}

    record CurrentUser(String username, List<String> roles) {

        static CurrentUser of(Authentication authentication) {
            return new CurrentUser(
                    authentication.getName(),
                    authentication.getAuthorities().stream()
                            .map(GrantedAuthority::getAuthority)
                            .sorted()
                            .toList());
        }
    }
}
