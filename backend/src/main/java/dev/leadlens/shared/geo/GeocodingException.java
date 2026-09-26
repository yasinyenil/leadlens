package dev.leadlens.shared.geo;

/** Nominatim could not be asked (network, 5xx, rate limited). Try again later; nothing was cached. */
public class GeocodingException extends RuntimeException {

    public GeocodingException(String message) {
        super(message);
    }

    public GeocodingException(String message, Throwable cause) {
        super(message, cause);
    }
}
