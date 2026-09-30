package dev.leadlens.collection.internal.osm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.leadlens.campaign.RegionType;
import dev.leadlens.collection.spi.CampaignRunContext;
import dev.leadlens.collection.spi.CampaignRunContext.Region;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OverpassQueryBuilderTest {

    private final OsmTagCatalog catalog = new OsmTagCatalog();
    private final OverpassQueryBuilder builder = new OverpassQueryBuilder(catalog);

    @Test
    void build_adminArea_filtersEveryStatementByTheBundeslandArea() {
        String query = queries(context(Region.adminArea("DE-NW"), List.of("building=warehouse"), List.of()));

        assertThat(query)
                .startsWith("[out:json][timeout:120];")
                .contains("area[\"ISO3166-2\"=\"DE-NW\"][\"admin_level\"=\"4\"]->.searchArea;")
                .contains("nwr[\"building\"=\"warehouse\"](area.searchArea);")
                .endsWith("out center tags;");
    }

    @Test
    void build_negativeTerms_excludeMatchingNamesFromEveryStatement() {
        CampaignRunContext context = new CampaignRunContext(
                UUID.randomUUID(),
                Region.adminArea("DE-NW"),
                List.of("craft=electrician"),
                List.of("Solartechnik"),
                List.of("Solarium", "Sonnenstudio"));

        String query = queries(context);

        // "Solar" in a name also finds tanning studios; the exclusion has to sit on every statement
        assertThat(query)
                .contains("nwr[\"craft\"=\"electrician\"][\"name\"!~\"Solarium|Sonnenstudio\",i](area.searchArea);");
    }

    @Test
    void build_withoutNegativeTerms_addsNoExclusion() {
        String query = queries(context(Region.adminArea("DE-NW"), List.of("building=warehouse"), List.of()));

        assertThat(query).doesNotContain("!~");
    }

    @Test
    void build_powerPlant_requiresAnOperator() {
        String query = queries(context(Region.adminArea("DE-NW"), List.of("plant:source=wind"), List.of()));

        // the operator is the company; a park without one cannot become a lead, so it is not fetched at all
        assertThat(query).contains("nwr[\"plant:source\"=\"wind\"][\"operator\"](area.searchArea);");
    }

    @Test
    void build_radius_usesAroundWithMetres() {
        String query = queries(context(Region.radius(51.3388, 6.5853, 25), List.of("industrial=warehouse"), List.of()));

        assertThat(query).contains("nwr[\"industrial\"=\"warehouse\"](around:25000,51.338800,6.585300);");
        assertThat(query).doesNotContain("searchArea");
    }

    @Test
    void build_seedTermsInARadius_combineTheNameRegexWithEveryPrimaryKey() {
        String query = queries(context(
                Region.radius(48.7758, 9.1829, 30), List.of("building=warehouse"), List.of("Logistik", "Spedition")));

        // docs/08: a bare name regex times out, so it is always paired with a primary tag
        assertThat(query)
                .contains("nwr[\"name\"~\"Logistik|Spedition\",i][\"office\"](around:30000,48.775800,9.182900);");
        assertThat(query).contains("[\"craft\"]").contains("[\"industrial\"]").contains("[\"building\"]");
    }

    @Test
    void build_seedTermsInAnAdminArea_areLeftToTheOtherSources() {
        String query =
                queries(context(Region.adminArea("DE-BW"), List.of("building=warehouse"), List.of("Lagerlogistik")));

        // Measured on DE-BW (S3-19): the instance answers a name regex over a Bundesland with a dispatcher timeout for
        // every primary key but one, and retrying them is what left the whole run with connect timeouts.
        assertThat(query).doesNotContain("[\"name\"~");
        assertThat(query).contains("nwr[\"building\"=\"warehouse\"](area.searchArea);");
    }

    @Test
    void build_shortSeedTerm_isIgnored() {
        String query =
                queries(context(Region.radius(48.7758, 9.1829, 30), List.of("building=warehouse"), List.of("AG")));

        assertThat(query).doesNotContain("name");
    }

    @Test
    void build_seedTermWithRegexCharacters_isEscaped() {
        String query = queries(context(
                Region.radius(48.7758, 9.1829, 30), List.of("building=warehouse"), List.of("Lager\"]|.*(evil)")));

        assertThat(query).contains("nwr[\"name\"~\"Lagerevil\",i]");
    }

    @Test
    void build_tagOutsideTheCatalog_isDroppedInsteadOfQueried() {
        String query =
                queries(context(Region.adminArea("DE-NW"), List.of("building=warehouse", "shop=weapons"), List.of()));

        assertThat(query).contains("building").doesNotContain("weapons");
    }

    @Test
    void build_withoutAnyApprovedTag_isRejected() {
        assertThatThrownBy(() -> builder.build(context(Region.adminArea("DE-NW"), List.of("shop=weapons"), List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("osm-tag-catalog.json");
    }

    @Test
    void build_severalTagsAndSeedTerms_asksOneQueryPerStatement() {
        List<String> queries = builder.build(context(
                Region.radius(48.7758, 9.1829, 30),
                List.of("building=warehouse", "industrial=warehouse"),
                List.of("Logistik")));

        // two tags plus one name search per primary key: the public instance refuses them as one union (S3-14)
        assertThat(queries).hasSize(2 + catalog.primaryKeys().size());
        assertThat(queries)
                .allSatisfy(query -> assertThat(query.lines()
                                .filter(line -> line.startsWith("nwr"))
                                .count())
                        .isEqualTo(1));
    }

    @Test
    void build_polygonRegion_isNotSupportedYet() {
        Region polygon = new Region(RegionType.POLYGON, null, null, null, null);

        assertThatThrownBy(() -> builder.build(context(polygon, List.of("building=warehouse"), List.of())))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** Every statement is its own query now (S3-14); most assertions care about the set, not about the split. */
    private String queries(CampaignRunContext context) {
        return String.join("\n", builder.build(context));
    }

    private static CampaignRunContext context(Region region, List<String> tags, List<String> seeds) {
        return new CampaignRunContext(UUID.randomUUID(), region, tags, seeds);
    }
}
