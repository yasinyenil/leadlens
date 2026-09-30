package dev.leadlens.collection.internal.wikidata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.leadlens.campaign.RegionType;
import dev.leadlens.collection.spi.CampaignRunContext;
import dev.leadlens.collection.spi.CampaignRunContext.Region;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WikidataQueryBuilderTest {

    @Test
    void build_bundesland_searchesPlacesInsideTheStateByIsoCode() {
        String query = WikidataQueryBuilder.build(context(Region.adminArea("DE-NW")), List.of("Logistik"), 500);

        assertThat(query)
                .contains("?state wdt:P300 \"DE-NW\"")
                .contains("?hq wdt:P131+ ?state")
                .contains("?company wdt:P159 ?hq")
                .contains("FILTER NOT EXISTS { ?company wdt:P576 ?dissolved }")
                .contains("LIMIT 500");
    }

    @Test
    void build_radius_searchesAroundTheCentreWithLongitudeFirst() {
        String query = WikidataQueryBuilder.build(context(Region.radius(51.3401, 6.5912, 25)), List.of("Lager"), 100);

        assertThat(query)
                .contains("wikibase:center \"Point(6.591200 51.340100)\"^^geo:wktLiteral")
                .contains("wikibase:radius \"25\"")
                .doesNotContain("P300");
    }

    @Test
    void build_terms_matchIndustryOrNameCaseInsensitively() {
        String query =
                WikidataQueryBuilder.build(context(Region.adminArea("DE-NW")), List.of("Kühlhaus", "Logistik"), 500);

        assertThat(query)
                .contains("CONTAINS(LCASE(?industryLabel), \"kühlhaus\") || CONTAINS(LCASE(?name), \"kühlhaus\")")
                .contains("CONTAINS(LCASE(?industryLabel), \"logistik\")");
    }

    @Test
    void build_termWithQuotes_cannotEndTheLiteral() {
        String query = WikidataQueryBuilder.build(
                context(Region.adminArea("DE-NW")), List.of("x\") } DELETE { ?s ?p ?o"), 500);

        assertThat(query).contains("\"x\\\") } delete { ?s ?p ?o\"");
    }

    @Test
    void build_noTerm_isRefused() {
        assertThatThrownBy(() -> WikidataQueryBuilder.build(context(Region.adminArea("DE-NW")), List.of(), 500))
                .isInstanceOf(WikidataException.class)
                .hasMessageContaining("search term");
    }

    @Test
    void build_polygon_isRefused() {
        Region polygon = new Region(RegionType.POLYGON, null, null, null, null);

        assertThatThrownBy(() -> WikidataQueryBuilder.build(context(polygon), List.of("Lager"), 500))
                .isInstanceOf(WikidataException.class);
    }

    private static CampaignRunContext context(Region region) {
        return new CampaignRunContext(UUID.randomUUID(), region, List.of(), List.of());
    }
}
