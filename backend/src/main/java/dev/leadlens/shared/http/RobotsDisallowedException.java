package dev.leadlens.shared.http;

import java.net.URI;

/**
 * The site's robots.txt forbids this URL for our user agent. Never caught and retried: bypassing robots.txt is on the
 * hard "do not" list (CLAUDE.md, ADR-0007).
 */
public class RobotsDisallowedException extends PoliteHttpException {

    private final transient URI uri;

    public RobotsDisallowedException(URI uri) {
        super("robots.txt disallows " + uri);
        this.uri = uri;
    }

    public URI uri() {
        return uri;
    }
}
