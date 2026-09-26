package dev.leadlens.collection.internal.places;

/** The run cannot use Google Places: no key, no usable region, or the API refused. */
class PlacesException extends RuntimeException {

    PlacesException(String message) {
        super(message);
    }
}
