package dev.leadlens.shared.geo;

import dev.leadlens.shared.http.FetchResponse;
import dev.leadlens.shared.http.PoliteHttpClient;
import dev.leadlens.shared.http.PoliteHttpException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.StringJoiner;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Nominatim (docs/08 row 6, ADR-0014): the OSMF usage policy allows this volume with an identifying User-Agent, at
 * most one request per second, and caching. {@link PoliteHttpClient} does the first two, {@code geocode_cache} the
 * third: an answer, a miss included, is never asked for again.
 *
 * <p>Structured search ({@code street}, {@code postalcode}, {@code city}) rather than free text, because the parts are
 * known and a free-text query invites a wrong match on a similar street elsewhere.
 */
@Component
@EnableConfigurationProperties(GeocodingProperties.class)
class NominatimGeocoder implements Geocoder {

    private final PoliteHttpClient http;
    private final GeocodingProperties properties;
    private final GeocodeCache cache;
    private final ObjectMapper json = new ObjectMapper();

    NominatimGeocoder(PoliteHttpClient http, GeocodingProperties properties, GeocodeCache cache) {
        this.http = http;
        this.properties = properties;
        this.cache = cache;
    }

    @Override
    public Optional<Point> locate(Address address) {
        if (!address.isLocatable()) {
            return Optional.empty();
        }
        String key = new StringJoiner("|")
                .add("search")
                .add(normalise(address.street()))
                .add(normalise(address.postalCode()))
                .add(normalise(address.city()))
                .add(normalise(address.countryCode()))
                .toString();
        Optional<GeocodeCache.Entry> cached = cache.find(key);
        if (cached.isPresent()) {
            return Optional.ofNullable(cached.get().point());
        }

        StringBuilder query = new StringBuilder("/search?format=jsonv2&limit=1&addressdetails=0");
        param(query, "street", address.street());
        param(query, "postalcode", address.postalCode());
        param(query, "city", address.city());
        param(query, "countrycodes", address.countryCode().toLowerCase(Locale.ROOT));
        JsonNode results = ask(query.toString());
        JsonNode first = results.isArray() && !results.isEmpty() ? results.get(0) : null;
        Point point = first == null
                ? null
                : new Point(first.path("lat").asDouble(), first.path("lon").asDouble());
        cache.store(key, new GeocodeCache.Entry(point, null));
        return Optional.ofNullable(point);
    }

    @Override
    public Optional<String> placeName(double latitude, double longitude) {
        // three decimals are about 100 m: close enough to share one answer, far below the size of a town
        String key = String.format(Locale.ROOT, "reverse|%.3f|%.3f", latitude, longitude);
        Optional<GeocodeCache.Entry> cached = cache.find(key);
        if (cached.isPresent()) {
            return Optional.ofNullable(cached.get().placeName());
        }

        JsonNode result = ask(String.format(
                Locale.ROOT,
                "/reverse?format=jsonv2&zoom=10&accept-language=de&lat=%.5f&lon=%.5f",
                latitude,
                longitude));
        JsonNode address = result.path("address");
        String name = null;
        for (String field : new String[] {"city", "town", "village", "municipality"}) {
            if (!address.path(field).asString("").isBlank()) {
                name = address.path(field).asString();
                break;
            }
        }
        cache.store(key, new GeocodeCache.Entry(name == null ? null : new Point(latitude, longitude), name));
        return Optional.ofNullable(name);
    }

    private JsonNode ask(String pathAndQuery) {
        URI uri = URI.create(properties.endpoint().toString().replaceAll("/$", "") + pathAndQuery);
        FetchResponse response;
        try {
            response = http.get(uri);
        } catch (PoliteHttpException unreachable) {
            throw new GeocodingException("Nominatim could not be reached: " + unreachable.getMessage(), unreachable);
        }
        if (!response.isSuccess()) {
            throw new GeocodingException("Nominatim answered " + response.status());
        }
        return json.readTree(response.body());
    }

    private static void param(StringBuilder query, String name, @Nullable String value) {
        if (value != null && !value.isBlank()) {
            query.append('&').append(name).append('=').append(URLEncoder.encode(value.trim(), StandardCharsets.UTF_8));
        }
    }

    private static String normalise(@Nullable String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.GERMAN);
    }
}
