package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * S0-04: the database image (infra/postgres) provides the extensions doc 07 requires, and they are reachable through
 * the application's search_path (`leadlens, public`).
 */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DatabaseExtensionsIT {

    private final JdbcTemplate jdbc;

    DatabaseExtensionsIT(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Test
    void extensions_databaseImage_containsAllRequiredExtensions() {
        var extensions = jdbc.queryForList("select extname from pg_extension", String.class);

        assertThat(extensions).contains("postgis", "vector", "pg_trgm", "unaccent");
    }

    @Test
    void postgis_appSearchPath_computesGeographyDistance() {
        // Düsseldorf -> Köln, about 34 km. Proves geography(Point,4326) works without schema-qualifying PostGIS.
        Double meters = jdbc.queryForObject(
                "select st_distance(st_point(6.7735, 51.2277, 4326)::geography, st_point(6.9603, 50.9375, 4326)::geography)",
                Double.class);

        assertThat(meters).isBetween(30_000.0, 40_000.0);
    }

    @Test
    void pgvector_appSearchPath_computesCosineDistance() {
        Double distance = jdbc.queryForObject("select '[1,0,0]'::vector <=> '[1,0,0]'::vector", Double.class);

        assertThat(distance).isEqualTo(0.0);
    }

    @Test
    void pgTrgmAndUnaccent_appSearchPath_supportFuzzyGermanNameMatching() {
        Double similarity = jdbc.queryForObject(
                "select similarity(unaccent('Köln Logistik'), unaccent('Koeln Logistik'))", Double.class);

        assertThat(similarity).isGreaterThan(0.5);
    }
}
