package dev.leadlens.shared.internal.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns exceptions into RFC 9457 {@code application/problem+json} (docs/02).
 * {@code @RestControllerAdvice} ≈ an exception filter / middleware in ASP.NET Core.
 */
@RestControllerAdvice
class GlobalErrorHandler {

    @ExceptionHandler(AuthenticationException.class)
    ProblemDetail handleAuthentication(AuthenticationException exception) {
        // Never echo which part was wrong, and never log the attempted username (docs/12).
        String detail = exception instanceof BadCredentialsException ? "Invalid username or password" : "Unauthorized";
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, detail);
        problem.setTitle("Unauthorized");
        return problem;
    }
}
