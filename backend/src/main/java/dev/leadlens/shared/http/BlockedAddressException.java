package dev.leadlens.shared.http;

import java.net.URI;

/** A URL that {@link AddressGuard} refuses to fetch: not on the public internet, or not http(s). */
public class BlockedAddressException extends PoliteHttpException {

    public BlockedAddressException(URI uri, String reason) {
        super(uri + " is not fetched: " + reason);
    }
}
