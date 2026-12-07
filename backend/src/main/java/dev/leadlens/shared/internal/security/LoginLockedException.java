package dev.leadlens.shared.internal.security;

import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

/** Too many failed logins: 429 with a {@code Retry-After}, as an RFC 9457 problem (≈ a ProblemDetails result). */
class LoginLockedException extends ErrorResponseException {

    LoginLockedException(Duration retryAfter) {
        super(HttpStatus.TOO_MANY_REQUESTS, problem(), null);
        long seconds = Math.max(1, retryAfter.toSeconds() + (retryAfter.toNanosPart() > 0 ? 1 : 0));
        getHeaders().set(HttpHeaders.RETRY_AFTER, String.valueOf(seconds));
    }

    private static ProblemDetail problem() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.TOO_MANY_REQUESTS, "Too many failed logins. Try again later.");
        problem.setTitle("Too Many Requests");
        return problem;
    }
}
