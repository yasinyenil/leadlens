package dev.leadlens.collection.internal.osm;

/** Overpass refused or answered something unusable. The run is marked FAILED; other sources continue (docs/08 §3). */
class OverpassException extends RuntimeException {

    OverpassException(String message) {
        super(message);
    }
}
