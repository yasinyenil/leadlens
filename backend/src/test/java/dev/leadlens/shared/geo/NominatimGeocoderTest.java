package dev.leadlens.shared.geo;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import dev.leadlens.shared.http.AddressGuard;
import dev.leadlens.shared.http.PoliteHttpClient;
import dev.leadlens.shared.http.PoliteHttpProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.URI;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** WireMock in the shape of Nominatim's jsonv2 answers; the cache is a map, so no database is involved. */
class NominatimGeocoderTest {

    private static final Geocoder.Address IMPRESSUM = new Geocoder.Address("Hafenstraße 12", "47809", "Krefeld", "DE");

    private WireMockServer server;
    private Map<String, GeocodeCache.Entry> cache;
    private NominatimGeocoder geocoder;

    @BeforeEach
    void start() {
        server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
        server.start();
        cache = new HashMap<>();
        geocoder = new NominatimGeocoder(http(), properties(), new MapCache(cache));
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void locate_knownAddress_returnsItsPointFromAStructuredSearch() {
        stubSearch("[{\"lat\": \"51.3401\", \"lon\": \"6.5912\", \"display_name\": \"Hafenstraße 12, Krefeld\"}]");

        Optional<Geocoder.Point> point = geocoder.locate(IMPRESSUM);

        assertThat(point).contains(new Geocoder.Point(51.3401, 6.5912));
        server.verify(getRequestedFor(urlPathEqualTo("/search"))
                .withQueryParam("street", equalTo("Hafenstraße 12"))
                .withQueryParam("postalcode", equalTo("47809"))
                .withQueryParam("city", equalTo("Krefeld"))
                .withQueryParam("countrycodes", equalTo("de"))
                .withQueryParam("format", equalTo("jsonv2"))
                .withQueryParam("limit", equalTo("1")));
    }

    @Test
    void locate_sameAddressTwice_asksNominatimOnce() {
        stubSearch("[{\"lat\": \"51.3401\", \"lon\": \"6.5912\"}]");

        geocoder.locate(IMPRESSUM);
        Optional<Geocoder.Point> again =
                geocoder.locate(new Geocoder.Address("  hafenstraße  12 ", "47809", "KREFELD", "DE"));

        assertThat(again).contains(new Geocoder.Point(51.3401, 6.5912));
        server.verify(1, getRequestedFor(urlPathEqualTo("/search")));
    }

    @Test
    void locate_unknownAddress_isEmptyAndTheMissIsCached() {
        stubSearch("[]");

        assertThat(geocoder.locate(IMPRESSUM)).isEmpty();
        assertThat(geocoder.locate(IMPRESSUM)).isEmpty();

        server.verify(1, getRequestedFor(urlPathEqualTo("/search")));
        assertThat(cache.values())
                .singleElement()
                .satisfies(entry -> assertThat(entry.found()).isFalse());
    }

    @Test
    void locate_addressWithoutPostalCodeOrCity_isNotAskedAtAll() {
        assertThat(geocoder.locate(new Geocoder.Address("Hafenstraße 12", null, " ", "DE")))
                .isEmpty();

        server.verify(0, getRequestedFor(urlPathEqualTo("/search")));
    }

    @Test
    void locate_nominatimUnavailable_throwsAndCachesNothing() {
        server.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> geocoder.locate(IMPRESSUM))
                .isInstanceOf(GeocodingException.class)
                .hasMessageContaining("503");
        assertThat(cache).isEmpty();
    }

    @Test
    void placeName_town_isReturnedAndCachedForNearbyPoints() {
        server.stubFor(get(urlPathEqualTo("/reverse"))
                .willReturn(okJson("{\"address\": {\"town\": \"Kempen\", \"county\": \"Kreis Viersen\"}}")));

        assertThat(geocoder.placeName(51.36412, 6.41901)).contains("Kempen");
        assertThat(geocoder.placeName(51.36398, 6.41923)).contains("Kempen"); // same three decimals

        server.verify(1, getRequestedFor(urlPathEqualTo("/reverse")).withQueryParam("zoom", equalTo("10")));
    }

    @Test
    void placeName_cityBeforeTown_isPreferred() {
        server.stubFor(get(urlPathEqualTo("/reverse"))
                .willReturn(okJson("{\"address\": {\"city\": \"Krefeld\", \"suburb\": \"Uerdingen\"}}")));

        assertThat(geocoder.placeName(51.3388, 6.5853)).contains("Krefeld");
    }

    @Test
    void placeName_nothingThere_isEmpty() {
        server.stubFor(get(urlPathEqualTo("/reverse")).willReturn(okJson("{\"error\": \"Unable to geocode\"}")));

        assertThat(geocoder.placeName(54.5, 7.0)).isEmpty();
    }

    private void stubSearch(String body) {
        server.stubFor(get(urlPathEqualTo("/search")).willReturn(okJson(body)));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder okJson(String body) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody(body);
    }

    private GeocodingProperties properties() {
        return new GeocodingProperties(URI.create("http://localhost:" + server.port()), true, 100, Duration.ofDays(90));
    }

    private static PoliteHttpClient http() {
        return new PoliteHttpClient(
                new PoliteHttpProperties(
                        "crawler@leadlens.test",
                        "LeadLensBot/1.0 (+mailto:{contact})",
                        Duration.ZERO,
                        Map.of(),
                        0,
                        Duration.ofSeconds(60),
                        Duration.ofSeconds(30),
                        Duration.ofHours(24),
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(10),
                        Map.of(),
                        Set.of("localhost")), // a documented API, like the real host (ADR-0014)
                new SimpleMeterRegistry(),
                AddressGuard.unrestrictedForTests());
    }

    private record MapCache(Map<String, GeocodeCache.Entry> entries) implements GeocodeCache {

        @Override
        public Optional<Entry> find(String query) {
            return Optional.ofNullable(entries.get(query));
        }

        @Override
        public void store(String query, Entry entry) {
            entries.put(query, entry);
        }
    }
}
