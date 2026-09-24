package dev.leadlens.shared.api;

/**
 * A requested resource does not exist. Lives in {@code shared} so the global error handler can map it to 404 without
 * depending on any feature module (ADR-0012).
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
