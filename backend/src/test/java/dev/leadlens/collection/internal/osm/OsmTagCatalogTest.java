package dev.leadlens.collection.internal.osm;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The committed catalog is what keeps a hallucinated OSM tag out of a query (docs/09 §3). */
class OsmTagCatalogTest {

    private final OsmTagCatalog catalog = new OsmTagCatalog();

    @Test
    void all_shippedCatalog_hasAboutOneHundredAndFiftyBusinessTags() {
        assertThat(catalog.all()).hasSizeGreaterThanOrEqualTo(140);
    }

    @Test
    void all_everyEntry_hasAGermanAndAnEnglishLabelAndAKnownKey() {
        for (OsmTagCatalog.Entry entry : catalog.all()) {
            assertThat(entry.german()).as(entry.tag()).isNotBlank();
            assertThat(entry.english()).as(entry.tag()).isNotBlank();
            assertThat(entry.key()).as(entry.tag()).isIn(catalog.primaryKeys());
            assertThat(entry.value()).as(entry.tag()).isNotBlank();
        }
    }

    @Test
    void primaryKeys_shippedCatalog_matchTheDocumentedSet() {
        assertThat(catalog.primaryKeys())
                .containsExactlyInAnyOrder(
                        "office", "shop", "craft", "industrial", "building", "amenity", "plant:source");
    }

    @Test
    void find_renewablePowerPlants_areInTheCatalog() {
        assertThat(catalog.contains("plant:source=solar")).isTrue();
        assertThat(catalog.contains("plant:source=wind")).isTrue();
        // power=generator is deliberately absent: it tags every rooftop panel, millions of them, and no operator
        assertThat(catalog.contains("power=generator")).isFalse();
    }

    @Test
    void find_warehouseTags_areInTheCatalogBecauseTheyAreTheFlagshipCampaign() {
        assertThat(catalog.contains("building=warehouse")).isTrue();
        assertThat(catalog.contains("industrial=warehouse")).isTrue();
        assertThat(catalog.contains("office=logistics")).isTrue();
    }

    @Test
    void find_unknownOrBlankTag_isEmpty() {
        assertThat(catalog.find("shop=weapons")).isEmpty();
        assertThat(catalog.find(null)).isEmpty();
    }
}
