package dev.leadlens.shared.http;

/** A fetch failed for good: network error, or retries exhausted. */
public class PoliteHttpException extends RuntimeException {

    public PoliteHttpException(String message) {
        super(message);
    }

    public PoliteHttpException(String message, Throwable cause) {
        super(message, cause);
    }
}
