package dev.leadlens.organization.internal;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.shared.Uuids;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * S2-09: locations without coordinates get them from Nominatim (WireMock here), once, and nothing else is touched.
 */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class GeocodingIT {

    private static final WireMockServer NOMINATIM =
            new WireMockServer(WireMockConfiguration.options().dynamicPort());

    @DynamicPropertySource
    static void nominatim(DynamicPropertyRegistry registry) {
        if (!NOMINATIM.isRunning()) {
            NOMINATIM.start();
        }
        registry.add("leadlens.geocoding.endpoint", () -> "http://localhost:" + NOMINATIM.port());
        registry.add("leadlens.http.contact-email", () -> "crawler@leadlens.test");
        registry.add("leadlens.http.default-delay", () -> "0s");
        registry.add("leadlens.http.max-retries", () -> "0");
        registry.add("leadlens.http.api-hosts", () -> "localhost");
    }

    @AfterAll
    static void stopNominatim() {
        NOMINATIM.stop();
    }

    private final GeocodingService geocoding;
    private final JdbcTemplate jdbc;

    GeocodingIT(GeocodingService geocoding, JdbcTemplate jdbc) {
        this.geocoding = geocoding;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void cleanUp() {
        NOMINATIM.resetAll();
        jdbc.update("delete from geocode_cache");
        jdbc.update("delete from location");
        jdbc.update("delete from organization");
    }

    @Test
    void geocodePending_impressumAddress_getsAPointFromNominatim() {
        UUID location = location(organization(), "Hafenstraße 12", "47809", "Krefeld");
        stubFound("47809", 51.3401, 6.5912);

        assertThat(geocoding.geocodePending()).isOne();

        assertThat(jdbc.queryForMap(
                        "select st_y(geom::geometry) as lat, st_x(geom::geometry) as lon, geocode_source "
                                + "from location where id = ?",
                        location))
                .containsEntry("lat", 51.3401)
                .containsEntry("lon", 6.5912)
                .containsEntry("geocode_source", "NOMINATIM");
    }

    @Test
    void geocodePending_locationWithCoordinates_isLeftAlone() {
        UUID organization = organization();
        jdbc.update("""
                insert into location (id, organization_id, kind, city, country_code, geom, geocode_source)
                values (?, ?, 'UNKNOWN', 'Krefeld', 'DE', st_point(6.6, 51.3, 4326)::geography, 'OSM')
                """, Uuids.v7(), organization);

        assertThat(geocoding.geocodePending()).isZero();
        NOMINATIM.verify(0, getRequestedFor(urlPathEqualTo("/search")));
    }

    @Test
    void geocodePending_sameAddressOfTwoCompanies_asksOnce() {
        location(organization(), "Hafenstraße 12", "47809", "Krefeld");
        location(organization(), "Hafenstraße 12", "47809", "Krefeld");
        stubFound("47809", 51.3401, 6.5912);

        assertThat(geocoding.geocodePending()).isEqualTo(2);

        NOMINATIM.verify(1, getRequestedFor(urlPathEqualTo("/search")));
    }

    @Test
    void geocodePending_unknownAddress_isMarkedAndNotAskedAgainSoon() {
        UUID location = location(organization(), "Nirgendwo 1", "99999", "Nirgendwo");
        NOMINATIM.stubFor(get(urlPathEqualTo("/search")).willReturn(json("[]")));

        assertThat(geocoding.geocodePending()).isZero();
        assertThat(geocoding.geocodePending()).isZero();

        NOMINATIM.verify(1, getRequestedFor(urlPathEqualTo("/search")));
        assertThat(jdbc.queryForObject(
                        "select geocode_attempted_at is not null from location where id = ?", Boolean.class, location))
                .isTrue();
    }

    @Test
    void geocodePending_nominatimDown_marksNothingSoTheNextRunTriesAgain() {
        UUID location = location(organization(), "Hafenstraße 12", "47809", "Krefeld");
        NOMINATIM.stubFor(get(urlPathEqualTo("/search")).willReturn(aResponse().withStatus(503)));

        assertThat(geocoding.geocodePending()).isZero();

        assertThat(jdbc.queryForObject(
                        "select geocode_attempted_at is null from location where id = ?", Boolean.class, location))
                .isTrue();
        assertThat(jdbc.queryForObject("select count(*) from geocode_cache", Integer.class))
                .isZero();
    }

    @Test
    void geocodePending_mergedOrganizationAndAddressWithoutCity_areSkipped() {
        UUID survivor = organization();
        UUID merged = organization();
        jdbc.update("update organization set merged_into = ? where id = ?", survivor, merged);
        location(merged, "Hafenstraße 12", "47809", "Krefeld");
        location(survivor, "Hafenstraße 12", null, null);

        assertThat(geocoding.geocodePending()).isZero();
        NOMINATIM.verify(0, getRequestedFor(urlPathEqualTo("/search")));
    }

    private void stubFound(String postalCode, double lat, double lon) {
        NOMINATIM.stubFor(get(urlPathEqualTo("/search"))
                .withQueryParam("postalcode", equalTo(postalCode))
                .willReturn(json("[{\"lat\": \"" + lat + "\", \"lon\": \"" + lon + "\"}]")));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder json(String body) {
        return aResponse()
                .withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody(body);
    }

    private UUID organization() {
        UUID id = Uuids.v7();
        jdbc.update(
                "insert into organization (id, name, name_normalized) values (?, ?, ?)",
                id,
                "Firma " + id,
                "firma " + id);
        return id;
    }

    private UUID location(UUID organization, String street, String postalCode, String city) {
        UUID id = Uuids.v7();
        jdbc.update("""
                insert into location (id, organization_id, kind, street, postal_code, city, country_code)
                values (?, ?, 'HQ', ?, ?, ?, 'DE')
                """, id, organization, street, postalCode, city);
        return id;
    }
}
