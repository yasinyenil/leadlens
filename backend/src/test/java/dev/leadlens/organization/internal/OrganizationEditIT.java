package dev.leadlens.organization.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.extraction.OrganizationCandidate;
import dev.leadlens.shared.Uuids;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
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

/**
 * S3-18: the sources are often almost right, so a person corrects the profile. What they decide has to stick — the
 * point of recording it as MANUAL is that the next crawl does not quietly put the old value back.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class OrganizationEditIT {

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;
    private final OrganizationService organizations;
    private UUID organizationId;
    private UUID campaignId;
    private UUID documentId;

    OrganizationEditIT(MockMvcTester mvc, JdbcTemplate jdbc, OrganizationService organizations) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.organizations = organizations;
    }

    @BeforeEach
    void seed() {
        jdbc.update("delete from field_provenance");
        jdbc.update("delete from contact_point");
        jdbc.update("delete from location");
        jdbc.update("delete from organization_alias");
        jdbc.update("delete from lead");
        jdbc.update("delete from organization");
        jdbc.update("delete from raw_document");
        jdbc.update("delete from campaign");

        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouses NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaignId);
        documentId = Uuids.v7();
        jdbc.update("""
                insert into raw_document (id, source, content_type, content, content_hash, fetched_at,
                                          processing_status)
                values (?, 'WEBSITE', 'text/html', '<html/>', 'hash-1', now(), 'LLM_DONE')
                """, documentId);

        organizationId = Uuids.v7();
        jdbc.update("""
                insert into organization (id, name, name_normalized, domain, description)
                values (?, 'Rheinlager Krefeld GmbH', 'rheinlager krefeld', 'alt-rheinlager.de', 'Lagert Waren.')
                """, organizationId);
    }

    @Test
    void patch_changedFields_areAppliedAndProvenAsManual() {
        MvcTestResult result = patch("""
                {"legalForm": "GmbH", "domain": "rheinlager-krefeld.de", "employeeRange": "50-249"}
                """);

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.domain").isEqualTo("rheinlager-krefeld.de");
        assertThat(result).bodyJson().extractingPath("$.legalForm").isEqualTo("GmbH");
        assertThat(result).bodyJson().extractingPath("$.employeeRange").isEqualTo("50-249");
        assertThat(methodsOf("domain")).containsExactly("MANUAL");
    }

    @Test
    void patch_emptyString_clearsWhatTheSourcesGotWrong() {
        MvcTestResult result = patch("{\"description\": \"\"}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.description").isNull();
    }

    @Test
    void patch_fieldsThatWereNotSent_areLeftAlone() {
        patch("{\"legalForm\": \"GmbH\"}");

        assertThat(profile()).bodyJson().extractingPath("$.description").isEqualTo("Lagert Waren.");
    }

    @Test
    void patch_aName_keepsTheOldOneAsAnAliasAndSurvivesTheNextCrawl() {
        patch("{\"name\": \"Rheinlager Krefeld GmbH & Co. KG\"}");

        // a later sighting from the highest-ranking source must not argue with a person (docs/09 §5)
        organizations.upsert(sighting("Rheinlager"), campaignId, SourceType.WEBSITE);

        assertThat(profile()).bodyJson().extractingPath("$.name").isEqualTo("Rheinlager Krefeld GmbH & Co. KG");
        assertThat(profile()).bodyJson().extractingPath("$.aliases").asArray().contains("Rheinlager");
    }

    @Test
    void patch_anEmployeeRangeTheSchemaDoesNotKnow_isRefused() {
        assertThat(patch("{\"employeeRange\": \"50-99\"}")).hasStatus(400);
    }

    @Test
    void patch_unknownOrganization_is404() {
        assertThat(mvc.patch()
                        .uri("/api/v1/organizations/" + Uuids.v7())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"legalForm\": \"GmbH\"}")
                        .with(csrf())
                        .exchange())
                .hasStatus(404);
    }

    @Test
    void addContact_theWebsiteNoSourceFound_isStoredAndProven() {
        MvcTestResult result = mvc.post()
                .uri("/api/v1/organizations/" + organizationId + "/contacts")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\": \"WEBSITE\", \"value\": \"https://rheinlager-krefeld.de\"}")
                .with(csrf())
                .exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.contacts[0].value").isEqualTo("https://rheinlager-krefeld.de");
        assertThat(methodsOf("website")).containsExactly("MANUAL");
    }

    @Test
    void addContact_anImpossibleType_isRefused() {
        assertThat(mvc.post()
                        .uri("/api/v1/organizations/" + organizationId + "/contacts")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\": \"CARRIER_PIGEON\", \"value\": \"grey one\"}")
                        .with(csrf())
                        .exchange())
                .hasStatus(400);
    }

    @Test
    void removeContact_aWrongNumber_takesItOffTheProfile() {
        mvc.post()
                .uri("/api/v1/organizations/" + organizationId + "/contacts")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\": \"PHONE\", \"value\": \"+4915100000\"}")
                .with(csrf())
                .exchange();
        UUID contactId = jdbc.queryForObject(
                "select id from contact_point where organization_id = ?", UUID.class, organizationId);

        assertThat(mvc.delete()
                        .uri("/api/v1/organizations/" + organizationId + "/contacts/" + contactId)
                        .with(csrf())
                        .exchange())
                .hasStatusOk();
        assertThat(profile()).bodyJson().extractingPath("$.contacts").asArray().isEmpty();
    }

    @Test
    void removeContact_someoneElsesContact_is404() {
        assertThat(mvc.delete()
                        .uri("/api/v1/organizations/" + organizationId + "/contacts/" + Uuids.v7())
                        .with(csrf())
                        .exchange())
                .hasStatus(404);
    }

    @Test
    void addLocation_anAddressTypedByHand_waitsForTheGeocoder() {
        MvcTestResult result = mvc.post()
                .uri("/api/v1/organizations/" + organizationId + "/locations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"kind": "WAREHOUSE", "street": "Hafenstraße 14", "postalCode": "47809", "city": "Krefeld"}
                        """)
                .with(csrf())
                .exchange();

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.locations[0].city").isEqualTo("Krefeld");
        // no coordinates yet: the geocoding job of S2-09 fills them, and that is what puts it on the map
        assertThat(result).bodyJson().extractingPath("$.locations[0].latitude").isNull();
    }

    @Test
    void addLocation_withoutAnySingleField_isRefused() {
        assertThat(mvc.post()
                        .uri("/api/v1/organizations/" + organizationId + "/locations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\": \"HQ\"}")
                        .with(csrf())
                        .exchange())
                .hasStatus(400);
    }

    @Test
    void removeLocation_anAddressFromTheWrongCompany_takesItOffTheProfile() {
        UUID locationId = Uuids.v7();
        jdbc.update("""
                insert into location (id, organization_id, kind, city, country_code)
                values (?, ?, 'UNKNOWN', 'Duisburg', 'DE')
                """, locationId, organizationId);

        assertThat(mvc.delete()
                        .uri("/api/v1/organizations/" + organizationId + "/locations/" + locationId)
                        .with(csrf())
                        .exchange())
                .hasStatusOk();
        assertThat(profile()).bodyJson().extractingPath("$.locations").asArray().isEmpty();
    }

    // --- helpers ---------------------------------------------------------------

    private MvcTestResult patch(String body) {
        return mvc.patch()
                .uri("/api/v1/organizations/" + organizationId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(csrf())
                .exchange();
    }

    private MvcTestResult profile() {
        return mvc.get().uri("/api/v1/organizations/" + organizationId).exchange();
    }

    private List<String> methodsOf(String field) {
        return jdbc.queryForList(
                "select method from field_provenance where entity_id = ? and field = ?",
                String.class,
                organizationId,
                field);
    }

    /** Resolves to the seeded organization by its domain (docs/09 §5 rule 1), the way a re-crawl would. */
    private OrganizationCandidate sighting(String name) {
        return OrganizationCandidate.fromOsm(
                documentId, name, List.of(), null, "alt-rheinlager.de", List.of(), List.of(), null, null, null, null);
    }
}
