package dev.leadlens.shared.geo;

import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Every Nominatim answer, a miss included, keyed by the normalised question (S2-09, {@code geocode_cache}). */
interface GeocodeCache {

    Optional<Entry> find(String query);

    void store(String query, Entry entry);

    /** @param point null for a miss */
    record Entry(Geocoder.@Nullable Point point, @Nullable String placeName) {

        boolean found() {
            return point != null;
        }
    }
}
