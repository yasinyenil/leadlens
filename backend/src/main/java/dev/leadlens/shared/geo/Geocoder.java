package dev.leadlens.shared.geo;

import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Addresses to coordinates and coordinates to place names (S2-09), backed by Nominatim at 1 request per second and a
 * permanent cache (docs/08 row 6). Every module may use it; nothing else talks to Nominatim.
 */
public interface Geocoder {

    /**
     * @return empty when Nominatim does not know the address, or the address has neither postal code nor city
     * @throws GeocodingException when Nominatim cannot be asked right now; nothing is cached then
     */
    Optional<Point> locate(Address address);

    /**
     * The city, town or village at a point, e.g. to search an API that takes place names.
     *
     * @throws GeocodingException when Nominatim cannot be asked right now
     */
    Optional<String> placeName(double latitude, double longitude);

    /** @param countryCode ISO 3166-1 alpha-2, e.g. DE */
    record Address(
            @Nullable String street,
            @Nullable String postalCode,
            @Nullable String city,
            String countryCode) {

        public boolean isLocatable() {
            return !isBlank(postalCode) || !isBlank(city);
        }

        private static boolean isBlank(@Nullable String value) {
            return value == null || value.isBlank();
        }
    }

    record Point(double latitude, double longitude) {}
}
