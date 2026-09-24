package dev.leadlens.campaign.internal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The committed regions-de.geojson is data the product depends on, so it gets its own test. */
class RegionCatalogTest {

    private final RegionCatalog catalog = new RegionCatalog();

    @Test
    void codes_shippedFile_containsAll16Bundeslaender() {
        assertThat(catalog.codes()).hasSize(16).contains("DE-NW", "DE-BY", "DE-BE", "DE-HH", "DE-BW", "DE-TH");
    }

    @Test
    void find_knownCode_returnsNameAndGeometry() {
        RegionCatalog.Region region = catalog.find("DE-NW").orElseThrow();

        assertThat(region.name()).isEqualTo("Nordrhein-Westfalen");
        assertThat(region.geoJson()).startsWith("{").contains("MultiPolygon").contains("coordinates");
    }

    @Test
    void find_lowerCaseCode_isAccepted() {
        assertThat(catalog.find("de-nw")).isPresent();
    }

    @Test
    void find_unknownCode_isEmpty() {
        assertThat(catalog.find("DE-XX")).isEmpty();
        assertThat(catalog.find(null)).isEmpty();
    }

    @Test
    void find_everyRegion_hasANameAndAPolygon() {
        for (String code : catalog.codes()) {
            RegionCatalog.Region region = catalog.find(code).orElseThrow();
            assertThat(region.name()).as(code).isNotBlank();
            assertThat(region.geoJson()).as(code).contains("coordinates");
        }
    }
}
