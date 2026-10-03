package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;

import dev.leadlens.shared.Uuids;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * S1-09: the leads list and the organization profile of docs/10, against a real database.
 *
 * <p>The rows are inserted directly rather than produced by the pipeline: the pipeline is covered by
 * {@code WebsiteToOrganizationIT}, and this is about what the API returns.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser
class LeadsApiIT {

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;

    private UUID campaignId;
    private UUID krefeld;
    private UUID duesseldorf;

    LeadsApiIT(MockMvcTester mvc, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void seed() {
        jdbc.update("delete from field_provenance");
        jdbc.update("delete from lead");
        jdbc.update("delete from person");
        jdbc.update("delete from contact_point");
        jdbc.update("delete from location");
        jdbc.update("delete from organization_alias");
        jdbc.update("delete from organization");
        jdbc.update("delete from raw_document");
        jdbc.update("delete from campaign");

        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaignId);

        krefeld = organization("Rheinlager GmbH & Co. KG", "Kontraktlogistik am Niederrhein", "Krefeld", "47809");
        duesseldorf = organization("Rheinische Spedition AG", "Stückgut und Teilladungen", "Düsseldorf", "40213");
        lead(krefeld);
        lead(duesseldorf);
    }

    @Test
    void leads_withoutFilters_returnsEveryLeadOfTheCampaign() {
        MvcTestResult result = leads("");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.items").asArray().hasSize(2);
    }

    @Test
    void leads_textFilter_matchesTheFullTextIndex() {
        MvcTestResult result = leadsWith("q", "Kontraktlogistik");

        assertThat(result)
                .bodyJson()
                .extractingPath("$.items[*].name")
                .asArray()
                .containsExactly("Rheinlager GmbH & Co. KG");
    }

    @Test
    void leads_cityFilter_matchesRegardlessOfCase() {
        // the filter is lower-cased on both sides, so the umlaut has to survive the round trip intact
        MvcTestResult result = leadsWith("city", "düsseldorf");

        assertThat(result)
                .bodyJson()
                .extractingPath("$.items[*].city")
                .asArray()
                .containsExactly("Düsseldorf");
    }

    @Test
    void leads_oneExactDay_returnsOnlyWhatWasFirstSeenThatDay() {
        firstSeenOn(krefeld, "2026-09-20");
        firstSeenOn(duesseldorf, "2026-09-21");

        // one exact day is the same day at both ends, which is all the UI sends for it (S3-20)
        MvcTestResult result = mvc.get()
                .uri("/api/v1/campaigns/" + campaignId + "/leads")
                .param("seenFrom", "2026-09-20")
                .param("seenTo", "2026-09-20")
                .exchange();

        assertThat(result).hasStatusOk();
        assertThat(result)
                .bodyJson()
                .extractingPath("$.items[*].name")
                .asArray()
                .containsExactly("Rheinlager GmbH & Co. KG");
    }

    @Test
    void leads_aRange_includesBothEnds() {
        // both leads get a day, so the assertions do not depend on what today happens to be
        firstSeenOn(krefeld, "2026-09-20");
        firstSeenOn(duesseldorf, "2026-10-05");

        assertThat(range("2026-09-20", "2026-09-20"))
                .bodyJson()
                .extractingPath("$.items[*].name")
                .asArray()
                .containsExactly("Rheinlager GmbH & Co. KG");
        assertThat(range("2026-09-19", "2026-09-21"))
                .bodyJson()
                .extractingPath("$.items[*].name")
                .asArray()
                .containsExactly("Rheinlager GmbH & Co. KG");
        assertThat(range("2026-09-21", "2026-09-30"))
                .bodyJson()
                .extractingPath("$.items")
                .asArray()
                .isEmpty();
    }

    @Test
    void leads_onlyOneEnd_isAnOpenEndedRange() {
        firstSeenOn(krefeld, "2026-01-05");
        firstSeenOn(duesseldorf, "2026-06-17");

        assertThat(range("2026-01-05", null))
                .bodyJson()
                .extractingPath("$.items")
                .asArray()
                .hasSize(2);
        assertThat(range(null, "2026-01-05"))
                .bodyJson()
                .extractingPath("$.items[*].name")
                .asArray()
                .containsExactly("Rheinlager GmbH & Co. KG");
    }

    @Test
    void leads_aRangeThatEndsBeforeItBegins_isRefused() {
        assertThat(mvc.get()
                        .uri("/api/v1/campaigns/" + campaignId + "/leads")
                        .param("seenFrom", "2026-09-21")
                        .param("seenTo", "2026-09-20")
                        .exchange())
                .hasStatus(400);
    }

    @Test
    void leads_filterThatMatchesNothing_returnsAnEmptyPage() {
        MvcTestResult result = leadsWith("city", "Hamburg");

        assertThat(result).bodyJson().extractingPath("$.items").asArray().isEmpty();
    }

    @Test
    void leads_unscoredLead_hasScoreZeroAndNoBreakdown() {
        MvcTestResult result = leads("");

        assertThat(result).bodyJson().extractingPath("$.items[0].score").isEqualTo(0);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.items[0].scoreBreakdown")
                .asArray()
                .isEmpty();
        assertThat(result).bodyJson().extractingPath("$.items[0].status").isEqualTo("NEW");
    }

    @Test
    void leads_limitSmallerThanTheResult_pagesByNumberAndReportsTheTotal() {
        assertThat(leads("?limit=1")).bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.items").asArray().hasSize(1);
            assertThat(json).extractingPath("$.page").isEqualTo(1);
            assertThat(json).extractingPath("$.total").isEqualTo(2);
            assertThat(json).extractingPath("$.totalPages").isEqualTo(2);
        });

        assertThat(leads("?limit=1&page=2")).bodyJson().satisfies(json -> {
            assertThat(json).extractingPath("$.items").asArray().hasSize(1);
            assertThat(json).extractingPath("$.page").isEqualTo(2);
            assertThat(json).extractingPath("$.total").isEqualTo(2);
        });
    }

    @Test
    void leads_totalCountsTheWholeFilteredResult_notJustThePage() {
        assertThat(leads("?limit=1&minScore=0"))
                .bodyJson()
                .extractingPath("$.total")
                .isEqualTo(2);
    }

    @Test
    void leads_pageBelowOne_isReadAsTheFirstPage() {
        assertThat(leads("?limit=1&page=0")).bodyJson().extractingPath("$.page").isEqualTo(1);
    }

    @Test
    void leads_anonymously_isUnauthorized() {
        MvcTestResult result = mvc.get()
                .uri("/api/v1/campaigns/{id}/leads", campaignId)
                .with(anonymous())
                .exchange();

        assertThat(result).hasStatus(401);
    }

    @Test
    void organization_existingId_returnsTheProfileWithItsProvenance() {
        MvcTestResult result =
                mvc.get().uri("/api/v1/organizations/{id}", krefeld).exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.name").isEqualTo("Rheinlager GmbH & Co. KG");
        assertThat(result).bodyJson().extractingPath("$.locations[0].city").isEqualTo("Krefeld");
        assertThat(result).bodyJson().extractingPath("$.provenance[0].field").isEqualTo("name");
        assertThat(result).bodyJson().extractingPath("$.provenance[0].evidence").isEqualTo("Rheinlager GmbH & Co. KG");
        assertThat(result).bodyJson().extractingPath("$.provenance[0].source").isEqualTo("WEBSITE");
    }

    @Test
    void organization_unknownId_isNotFound() {
        MvcTestResult result =
                mvc.get().uri("/api/v1/organizations/{id}", Uuids.v7()).exchange();

        assertThat(result).hasStatus(404);
    }

    @Test
    void map_leadsWithCoordinates_areGeoJsonFeatures() {
        jdbc.update("update location set geom = st_point(6.5912, 51.3401, 4326)::geography where city = ?", "Krefeld");

        MvcTestResult result =
                mvc.get().uri("/api/v1/campaigns/" + campaignId + "/map").exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("FeatureCollection");
        assertThat(result).bodyJson().extractingPath("$.features").asArray().hasSize(1);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.features[0].properties.name")
                .isEqualTo("Rheinlager GmbH & Co. KG");
        // GeoJSON is longitude first (RFC 7946), which is the opposite of how everyone says it out loud
        assertThat(result)
                .bodyJson()
                .extractingPath("$.features[0].geometry.coordinates[0]")
                .isEqualTo(6.5912);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.features[0].geometry.coordinates[1]")
                .isEqualTo(51.3401);
    }

    @Test
    void map_leadWithoutCoordinates_isLeftOut() {
        MvcTestResult result =
                mvc.get().uri("/api/v1/campaigns/" + campaignId + "/map").exchange();

        // both organizations exist, neither has a geom yet
        assertThat(result).bodyJson().extractingPath("$.features").asArray().isEmpty();
    }

    @Test
    void map_takesTheSameFiltersAsTheList() {
        jdbc.update("update location set geom = st_point(6.7735, 51.2277, 4326)::geography");

        MvcTestResult result = mvc.get()
                .uri("/api/v1/campaigns/" + campaignId + "/map")
                .param("city", "Krefeld")
                .exchange();

        assertThat(result).bodyJson().extractingPath("$.features").asArray().hasSize(1);
    }

    // --- helpers ---------------------------------------------------------------

    /** The list for a date range; either end may be null, which asks an open-ended one. */
    private MvcTestResult range(@Nullable String from, @Nullable String to) {
        var request = mvc.get().uri("/api/v1/campaigns/" + campaignId + "/leads");
        if (from != null) {
            request = request.param("seenFrom", from);
        }
        if (to != null) {
            request = request.param("seenTo", to);
        }
        return request.exchange();
    }

    private MvcTestResult leads(String query) {
        return mvc.get()
                .uri("/api/v1/campaigns/" + campaignId + "/leads" + query)
                .exchange();
    }

    /** Passes the filter as a request parameter rather than in the query string, so MockMvc does not have to
     * guess the encoding of an umlaut. */
    private MvcTestResult leadsWith(String name, String value) {
        return mvc.get()
                .uri("/api/v1/campaigns/" + campaignId + "/leads")
                .param(name, value)
                .exchange();
    }

    private UUID organization(String name, String description, String city, String postalCode) {
        UUID id = Uuids.v7();
        jdbc.update("""
                insert into organization (id, name, name_normalized, description, domain)
                values (?, ?, lower(?), ?, ?)
                """, id, name, name, description, city.toLowerCase(Locale.GERMAN) + "-test.de");
        jdbc.update("""
                insert into location (id, organization_id, kind, city, postal_code, country_code)
                values (?, ?, 'UNKNOWN', ?, ?, 'DE')
                """, Uuids.v7(), id, city, postalCode);
        UUID documentId = Uuids.v7();
        jdbc.update("""
                insert into raw_document (id, source, external_id, url, content_type, content, content_hash,
                                          fetched_at)
                values (?, 'WEBSITE', ?, ?, 'text/html', '<html></html>', md5(?), now())
                """, documentId, "https://" + id + "/impressum", "https://" + id + "/impressum", id.toString());
        jdbc.update("""
                insert into field_provenance (id, entity_type, entity_id, field, raw_document_id, method,
                                              confidence, evidence, observed_at)
                values (?, 'organization', ?, 'name', ?, 'LLM', 1.0, ?, now())
                """, Uuids.v7(), id, documentId, name);
        return id;
    }

    private void lead(UUID organizationId) {
        jdbc.update("""
                insert into lead (id, campaign_id, organization_id, score, score_breakdown,
                                  first_seen_at, last_scored_at)
                values (?, ?, ?, 0, '{}'::jsonb, now(), now())
                """, Uuids.v7(), campaignId, organizationId);
    }

    /** Moves a lead's first sighting to noon of that day in Berlin, which is the day the filter asks about. */
    private void firstSeenOn(UUID organizationId, String day) {
        jdbc.update(
                "update lead set first_seen_at = (?::date + time '12:00') at time zone 'Europe/Berlin' "
                        + "where organization_id = ?",
                day,
                organizationId);
    }
}
