package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** S1-01: campaign CRUD of docs/10, including the region polygon PostGIS resolves. */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser
class CampaignApiIT {

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;

    CampaignApiIT(MockMvcTester mvc, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.jdbc = jdbc;
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from campaign");
        jdbc.update("delete from campaign_type");
    }

    @Test
    void create_adminAreaCampaign_resolvesTheBundeslandPolygon() {
        MvcTestResult result = post("""
                {"name":"Warehouse NRW","regionType":"ADMIN_AREA","regionCode":"DE-NW","sources":["OSM","WEBSITE"]}
                """);

        assertThat(result).hasStatus(201);
        assertThat(result).bodyJson().extractingPath("$.regionName").isEqualTo("Nordrhein-Westfalen");
        assertThat(result).bodyJson().extractingPath("$.status").isEqualTo("ACTIVE");

        // NRW is about 34,000 km²; the simplification must not have mangled it
        Double areaSquareKm =
                jdbc.queryForObject("select st_area(region_polygon) / 1000000 from campaign", Double.class);
        assertThat(areaSquareKm).isBetween(32_000.0, 36_000.0);
    }

    @Test
    void create_adminAreaCampaign_containsItsOwnCitiesAndNotOthers() {
        post("""
             {"name":"Warehouse NRW","regionType":"ADMIN_AREA","regionCode":"DE-NW","sources":["OSM"]}
             """);

        assertThat(covers(6.7735, 51.2277)).as("Düsseldorf is in NRW").isTrue();
        assertThat(covers(6.9603, 50.9375)).as("Köln is in NRW").isTrue();
        assertThat(covers(11.5820, 48.1351)).as("München is not").isFalse();
    }

    @Test
    void create_radiusCampaign_storesCentreAndBuffersIt() {
        MvcTestResult result = post("""
                {"name":"Around Krefeld","regionType":"RADIUS","centerLatitude":51.3388,"centerLongitude":6.5853,
                 "radiusKm":25,"sources":["OSM","JOBSUCHE"]}
                """);

        assertThat(result).hasStatus(201);
        assertThat(result).bodyJson().extractingPath("$.radiusKm").isEqualTo(25);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.centerLatitude")
                .asNumber()
                .isEqualTo(51.3388);

        // a 25 km disc is about 1,960 km²
        Double areaSquareKm =
                jdbc.queryForObject("select st_area(region_polygon) / 1000000 from campaign", Double.class);
        assertThat(areaSquareKm).isBetween(1_800.0, 2_100.0);
        assertThat(covers(6.5853, 51.3388)).as("the centre itself").isTrue();
        assertThat(covers(6.9603, 50.9375)).as("Köln is 50 km away").isFalse();
    }

    @Test
    void create_unknownRegionCode_isRejectedWithProblemDetail() {
        MvcTestResult result = post("""
                {"name":"Nowhere","regionType":"ADMIN_AREA","regionCode":"DE-XX","sources":["OSM"]}
                """);

        assertThat(result).hasStatus(400).hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("DE-XX");
    }

    @Test
    void create_polygonRegion_isRejectedUntilTheWizardCanDrawOne() {
        MvcTestResult result = post("""
                {"name":"Drawn","regionType":"POLYGON","sources":["OSM"]}
                """);

        assertThat(result).hasStatus(400);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("POLYGON");
    }

    @Test
    void create_radiusWithoutCentre_isRejected() {
        MvcTestResult result = post("""
                {"name":"Broken","regionType":"RADIUS","radiusKm":10,"sources":["OSM"]}
                """);

        assertThat(result).hasStatus(400);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("centerLatitude");
    }

    @Test
    void create_withoutSources_isRejectedByBeanValidation() {
        MvcTestResult result = post("""
                {"name":"No sources","regionType":"ADMIN_AREA","regionCode":"DE-NW","sources":[]}
                """);

        assertThat(result).hasStatus(400);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("sources");
    }

    @Test
    void create_invalidCron_isRejected() {
        MvcTestResult result = post("""
                {"name":"Bad cron","regionType":"ADMIN_AREA","regionCode":"DE-NW","sources":["OSM"],
                 "scheduleCron":"every night please"}
                """);

        assertThat(result).hasStatus(400);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("cron");
    }

    @Test
    void create_nightlyCron_isAccepted() {
        MvcTestResult result = post("""
                {"name":"Warehouse NRW","regionType":"ADMIN_AREA","regionCode":"DE-NW","sources":["OSM"],
                 "scheduleCron":"0 0 2 * * *"}
                """);

        assertThat(result).hasStatus(201);
        assertThat(result).bodyJson().extractingPath("$.scheduleCron").isEqualTo("0 0 2 * * *");
    }

    @Test
    void patch_name_changesOnlyThatField() throws Exception {
        String id = createNrwCampaign();

        assertThat(mvc.patch()
                        .uri("/api/v1/campaigns/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Warehouse NRW 2026\"}")
                        .with(csrf()))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.name")
                .isEqualTo("Warehouse NRW 2026");

        assertThat(mvc.get().uri("/api/v1/campaigns/" + id))
                .bodyJson()
                .extractingPath("$.regionCode")
                .isEqualTo("DE-NW");
    }

    @Test
    void patch_regionToRadius_replacesThePolygon() throws Exception {
        String id = createNrwCampaign();

        assertThat(mvc.patch()
                        .uri("/api/v1/campaigns/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"regionType":"RADIUS","centerLatitude":51.3388,"centerLongitude":6.5853,"radiusKm":10}
                                """)
                        .with(csrf()))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.regionCode")
                .isNull();

        Double areaSquareKm =
                jdbc.queryForObject("select st_area(region_polygon) / 1000000 from campaign", Double.class);
        assertThat(areaSquareKm).isLessThan(500.0); // no longer all of NRW
    }

    @Test
    void delete_campaign_archivesItInsteadOfDeleting() throws Exception {
        String id = createNrwCampaign();

        assertThat(mvc.delete().uri("/api/v1/campaigns/" + id).with(csrf())).hasStatus(204);

        assertThat(jdbc.queryForObject("select status from campaign", String.class))
                .isEqualTo("ARCHIVED");
        assertThat(mvc.get().uri("/api/v1/campaigns"))
                .bodyJson()
                .extractingPath("$.items")
                .asArray()
                .isEmpty();
        assertThat(mvc.get().uri("/api/v1/campaigns?includeArchived=true"))
                .bodyJson()
                .extractingPath("$.items")
                .asArray()
                .hasSize(1);
    }

    @Test
    void get_unknownId_is404() {
        assertThat(mvc.get().uri("/api/v1/campaigns/00000000-0000-7000-8000-000000000000"))
                .hasStatus(404)
                .hasContentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void list_moreThanOnePage_countsEveryMatchAndServesTheAskedForPage() throws Exception {
        for (int i = 0; i < 3; i++) {
            createNrwCampaign();
        }

        assertThat(mvc.get().uri("/api/v1/campaigns?limit=2")).bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.items").asArray().hasSize(2);
            assertThat(json).extractingPath("$.page").isEqualTo(1);
            assertThat(json).extractingPath("$.pageSize").isEqualTo(2);
            assertThat(json).extractingPath("$.total").isEqualTo(3);
            assertThat(json).extractingPath("$.totalPages").isEqualTo(2);
        });

        assertThat(mvc.get().uri("/api/v1/campaigns?limit=2&page=2")).bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.items").asArray().hasSize(1);
            assertThat(json).extractingPath("$.page").isEqualTo(2);
            assertThat(json).extractingPath("$.total").isEqualTo(3);
        });
    }

    @Test
    void list_pageBeyondTheEnd_isEmptyButStillCountsTheTotal() throws Exception {
        createNrwCampaign();

        assertThat(mvc.get().uri("/api/v1/campaigns?limit=2&page=9")).bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.items").asArray().isEmpty();
            assertThat(json).extractingPath("$.total").isEqualTo(1);
        });
    }

    @Test
    void regions_endpoint_listsAll16Bundeslaender() {
        assertThat(mvc.get().uri("/api/v1/campaigns/regions"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$")
                .asArray()
                .hasSize(16);
    }

    // --- campaign types (S3-24) ------------------------------------------------

    @Test
    void create_withTypes_storesThemAndOffersThemInThePicker() {
        MvcTestResult result = post("""
                {"name":"Wind Kassel","regionType":"ADMIN_AREA","regionCode":"DE-HE","sources":["OSM"],
                 "types":["Windenergie","  Erneuerbare   Energien "]}
                """);

        assertThat(result).hasStatus(201);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.types")
                .asArray()
                .containsExactly("Erneuerbare Energien", "Windenergie");
        assertThat(mvc.get().uri("/api/v1/campaigns/types"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$")
                .asArray()
                .containsExactly("Erneuerbare Energien", "Windenergie");
    }

    @Test
    void create_withoutTypes_hasAnEmptyList() {
        MvcTestResult result = post("""
                {"name":"Warehouse NRW","regionType":"ADMIN_AREA","regionCode":"DE-NW","sources":["OSM"]}
                """);

        assertThat(result).bodyJson().extractingPath("$.types").asArray().isEmpty();
    }

    @Test
    void create_typeInAnotherSpelling_reusesTheExistingType() {
        createWithTypes("First", "Windenergie");

        MvcTestResult second = createWithTypes("Second", "windenergie");

        assertThat(second).bodyJson().extractingPath("$.types").asArray().containsExactly("Windenergie");
        assertThat(jdbc.queryForObject("select count(*) from campaign_type", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void create_typeNameTooLong_isRejected() {
        MvcTestResult result = createWithTypes("Too long", "x".repeat(41));

        assertThat(result).hasStatus(400);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("40 characters");
    }

    @Test
    void patch_types_replacesTheListAndForgetsATypeNobodyHas() throws Exception {
        String id = idOf(createWithTypes("Wind Kassel", "Windenergie", "Hessen"));

        assertThat(mvc.patch()
                        .uri("/api/v1/campaigns/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"types\":[\"Hessen\",\"Solar\"]}")
                        .with(csrf()))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.types")
                .asArray()
                .containsExactly("Hessen", "Solar");

        assertThat(mvc.get().uri("/api/v1/campaigns/types"))
                .bodyJson()
                .extractingPath("$")
                .asArray()
                .containsExactly("Hessen", "Solar");
    }

    @Test
    void patch_withoutTypes_leavesThemAlone() throws Exception {
        String id = idOf(createWithTypes("Wind Kassel", "Windenergie"));

        assertThat(mvc.patch()
                        .uri("/api/v1/campaigns/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Wind Nordhessen\"}")
                        .with(csrf()))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.types")
                .asArray()
                .containsExactly("Windenergie");
    }

    @Test
    void list_withTypeFilter_returnsOnlyCampaignsThatHaveEveryType() {
        createWithTypes("Wind Hessen", "Windenergie", "Hessen");
        createWithTypes("Solar Hessen", "Solar", "Hessen");
        createWithTypes("Wind Bayern", "Windenergie", "Bayern");

        assertThat(mvc.get().uri("/api/v1/campaigns?type=Hessen")).bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.total").isEqualTo(2);
            assertThat(json).extractingPath("$.items[*].name").asArray().containsExactly("Wind Hessen", "Solar Hessen");
        });
        assertThat(mvc.get().uri("/api/v1/campaigns?type=hessen&type=Windenergie"))
                .bodyJson()
                .satisfies(json -> {
                    assertThat(json).extractingPath("$.total").isEqualTo(1);
                    assertThat(json).extractingPath("$.items[0].name").isEqualTo("Wind Hessen");
                    assertThat(json)
                            .extractingPath("$.items[0].types")
                            .asArray()
                            .containsExactly("Hessen", "Windenergie");
                });
        assertThat(mvc.get().uri("/api/v1/campaigns?type=Wasserstoff"))
                .bodyJson()
                .extractingPath("$.total")
                .isEqualTo(0);
    }

    @Test
    void list_withTypeFilter_stillHidesArchivedCampaigns() throws Exception {
        String id = idOf(createWithTypes("Wind Hessen", "Windenergie"));
        assertThat(mvc.delete().uri("/api/v1/campaigns/" + id).with(csrf())).hasStatus(204);

        assertThat(mvc.get().uri("/api/v1/campaigns?type=Windenergie"))
                .bodyJson()
                .extractingPath("$.total")
                .isEqualTo(0);
        assertThat(mvc.get().uri("/api/v1/campaigns?type=Windenergie&includeArchived=true"))
                .bodyJson()
                .extractingPath("$.total")
                .isEqualTo(1);
    }

    // --- helpers ---------------------------------------------------------------

    private MvcTestResult post(String body) {
        return mvc.post()
                .uri("/api/v1/campaigns")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(csrf())
                .exchange();
    }

    private String createNrwCampaign() throws Exception {
        return idOf(post("""
                {"name":"Warehouse NRW","regionType":"ADMIN_AREA","regionCode":"DE-NW","sources":["OSM"]}
                """));
    }

    private MvcTestResult createWithTypes(String name, String... types) {
        return post("""
                {"name":"%s","regionType":"ADMIN_AREA","regionCode":"DE-HE","sources":["OSM"],"types":["%s"]}
                """.formatted(name, String.join("\",\"", types)));
    }

    private static String idOf(MvcTestResult created) throws Exception {
        return created.getResponse().getContentAsString().split("\"id\":\"")[1].split("\"")[0];
    }

    /** Whether the campaign's resolved region contains this point. */
    private boolean covers(double longitude, double latitude) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select st_covers(region_polygon, st_point(?, ?, 4326)::geography) from campaign",
                Boolean.class,
                longitude,
                latitude));
    }
}
