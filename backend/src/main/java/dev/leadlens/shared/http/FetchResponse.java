package dev.leadlens.shared.http;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * One fetched document. Returned for any status the server finally answered with, including 4xx: connectors decide
 * what a 404 means for them.
 */
public record FetchResponse(URI uri, int status, String body, Map<String, List<String>> headers) {

    public boolean isSuccess() {
        return status >= 200 && status < 300;
    }

    /** Header lookup, case-insensitive as HTTP requires. */
    public Optional<String> header(String name) {
        return headers.entrySet().stream()
                .filter(entry -> entry.getKey().equalsIgnoreCase(name))
                .flatMap(entry -> entry.getValue().stream())
                .findFirst();
    }

    public Optional<String> contentType() {
        return header("Content-Type");
    }
}
