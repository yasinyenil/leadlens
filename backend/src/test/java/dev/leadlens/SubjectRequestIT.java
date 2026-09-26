package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import dev.leadlens.compliance.SuppressionKeys;
import dev.leadlens.compliance.SuppressionKind;
import dev.leadlens.compliance.Suppressions;
import dev.leadlens.shared.Uuids;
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

/** S3-05: access and erasure requests across the modules that hold personal data. */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class SubjectRequestIT {

    private static final String EMAIL = "max.muster@rheinlager.example";

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;
    private final Suppressions suppressions;
    private UUID rheinlager;
    private UUID namesakeCompany;
    private UUID max;
    private UUID namesake;
    private UUID impressum;
    private UUID note;

    SubjectRequestIT(MockMvcTester mvc, JdbcTemplate jdbc, Suppressions suppressions) {
        this.mvc = mvc;
        this.jdbc = jdbc;
        this.suppressions = suppressions;
    }

    @BeforeEach
    void seed() {
        rheinlager = organization("Rheinlager Krefeld GmbH");
        namesakeCompany = organization("Kühlhaus Köln GmbH");
        max = person(rheinlager, "Max  Muster");
        namesake = person(namesakeCompany, "Max Muster");
        jdbc.update("""
                insert into contact_point (id, organization_id, person_id, type, value, is_generic)
                values (?, ?, ?, 'EMAIL', ?, false), (?, ?, null, 'EMAIL', 'info@rheinlager.example', true)
                """, Uuids.v7(), rheinlager, max, EMAIL, Uuids.v7(), rheinlager);
        impressum = Uuids.v7();
        jdbc.update("""
                insert into raw_document (id, source, external_id, url, content_type, content, clean_text, content_hash,
                                          fetched_at, processing_status)
                values (?, 'WEBSITE', 'https://rheinlager.example/impressum', 'https://rheinlager.example/impressum',
                        'text/html', '<p>Geschäftsführer: Max Muster</p>', 'Geschäftsführer: Max Muster', 'h1', now(),
                        'LLM_DONE')
                """, impressum);
        jdbc.update("""
                insert into field_provenance (id, entity_type, entity_id, field, raw_document_id, method, confidence,
                                              evidence, observed_at)
                values (?, 'organization', ?, 'person:Max Muster', ?, 'LLM', 1.0, 'Geschäftsführer: Max Muster', now()),
                       (?, 'organization', ?, 'name', ?, 'LLM', 1.0, 'Rheinlager Krefeld GmbH', now())
                """, Uuids.v7(), rheinlager, impressum, Uuids.v7(), rheinlager, impressum);
        UUID lead = lead(rheinlager);
        note = Uuids.v7();
        jdbc.update("""
                insert into lead_activity (id, lead_id, type, body, created_by)
                values (?, ?, 'CALL', 'Spoke to max muster, call back in May', 'admin'),
                       (?, ?, 'NOTE', 'Warehouse in Krefeld, 12,000 m²', 'admin')
                """, note, lead, Uuids.v7(), lead);
    }

    @Test
    void export_byName_returnsEveryHoldingWithSourcesAndAuditsWithoutTheName() {
        MvcTestResult result = request("{\"type\": \"EXPORT\", \"name\": \"Max Muster\"}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.type").isEqualTo("EXPORT");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.holdings.person")
                .asArray()
                .hasSize(2);
        assertThat(result)
                .bodyJson()
                .extractingPath(
                        "$.holdings.person[?(@.organizationName == 'Rheinlager Krefeld GmbH')].contacts[0].value")
                .asArray()
                .containsExactly(EMAIL);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.holdings.person[?(@.organizationName == 'Rheinlager Krefeld GmbH')].sources[0].url")
                .asArray()
                .containsExactly("https://rheinlager.example/impressum");
        assertThat(result)
                .bodyJson()
                .extractingPath("$.holdings.leadActivity")
                .asArray()
                .hasSize(1);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.holdings.rawDocument[0].url")
                .isEqualTo("https://rheinlager.example/impressum");
        assertThat(jdbc.queryForObject(
                        "select details::text from audit_event where action = 'SUBJECT_EXPORT'", String.class))
                .contains("\"person\": 2")
                .doesNotContainIgnoringCase("muster");
    }

    @Test
    void delete_atCompany_erasesThePersonThereAndSuppressesThem() {
        MvcTestResult result =
                request("{\"type\": \"DELETE\", \"name\": \"max muster\", \"organizationId\": \"" + rheinlager + "\"}");

        assertThat(result).hasStatusOk();
        assertThat(result).bodyJson().extractingPath("$.deleted.person").isEqualTo(3); // provenance, contact, person
        assertThat(result).bodyJson().extractingPath("$.suppressed").asArray().containsExactly("M. M.");
        assertThat(count("select count(*) from person where id = ?", max)).isZero();
        assertThat(count("select count(*) from contact_point where value = ?", EMAIL))
                .isZero();
        assertThat(count("select count(*) from field_provenance where field like 'person:%'"))
                .isZero();
        assertThat(count("select count(*) from field_provenance where field = 'name'"))
                .isOne();
        assertThat(jdbc.queryForObject("select body from lead_activity where id = ?", String.class, note))
                .isEqualTo("Spoke to [removed], call back in May");
        assertThat(jdbc.queryForObject("select content from raw_document where id = ?", String.class, impressum))
                .isEmpty();
        // the namesake at another company is someone else, and the company's own address stays
        assertThat(count("select count(*) from person where id = ?", namesake)).isOne();
        assertThat(count("select count(*) from contact_point where value = 'info@rheinlager.example'"))
                .isOne();
        assertThat(suppressions
                        .matcher()
                        .isSuppressed(
                                SuppressionKind.PERSON_NAME_ORG, SuppressionKeys.person("Max Muster", rheinlager)))
                .isTrue();
        assertThat(suppressions
                        .matcher()
                        .isSuppressed(
                                SuppressionKind.PERSON_NAME_ORG, SuppressionKeys.person("Max Muster", namesakeCompany)))
                .isFalse();
        assertThat(jdbc.queryForObject(
                        "select details::text from audit_event where action = 'SUBJECT_DELETE'", String.class))
                .doesNotContainIgnoringCase("muster");
    }

    @Test
    void delete_byEmail_erasesThePersonBehindItAndSuppressesTheAddress() {
        MvcTestResult result =
                request("{\"type\": \"DELETE\", \"name\": \"Max Muster\", \"email\": \"" + EMAIL.toUpperCase() + "\"}");

        assertThat(result).hasStatusOk();
        assertThat(count("select count(*) from person where id = ?", max)).isZero();
        assertThat(count("select count(*) from person where id = ?", namesake)).isOne();
        assertThat(suppressions.matcher().isSuppressed(SuppressionKind.EMAIL, EMAIL))
                .isTrue();
        assertThat(suppressions
                        .matcher()
                        .isSuppressed(
                                SuppressionKind.PERSON_NAME_ORG, SuppressionKeys.person("Max Muster", rheinlager)))
                .isTrue();
    }

    @Test
    void delete_nameOnly_isRefused() {
        MvcTestResult result = request("{\"type\": \"DELETE\", \"name\": \"Max Muster\"}");

        assertThat(result).hasStatus(400);
        assertThat(count("select count(*) from person")).isEqualTo(2);
    }

    @Test
    void delete_twice_secondRunFindsNothingAndDoesNotFail() {
        String body = "{\"type\": \"DELETE\", \"name\": \"Max Muster\", \"organizationId\": \"" + rheinlager + "\"}";
        request(body);

        MvcTestResult again = request(body);

        assertThat(again).hasStatusOk();
        assertThat(again).bodyJson().extractingPath("$.deleted.person").isEqualTo(0);
        assertThat(again).bodyJson().extractingPath("$.suppressed").asArray().isEmpty();
    }

    private MvcTestResult request(String json) {
        return mvc.post()
                .uri("/api/v1/compliance/subject-requests")
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json)
                .exchange();
    }

    private UUID organization(String name) {
        UUID id = Uuids.v7();
        jdbc.update("insert into organization (id, name, name_normalized) values (?, ?, lower(?))", id, name, name);
        return id;
    }

    private UUID person(UUID organization, String name) {
        UUID id = Uuids.v7();
        jdbc.update("""
                insert into person (id, organization_id, full_name, role, last_confirmed_at)
                values (?, ?, ?, 'Geschäftsführer', now())
                """, id, organization, name);
        return id;
    }

    private UUID lead(UUID organization) {
        UUID campaign = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaign);
        UUID id = Uuids.v7();
        jdbc.update("""
                insert into lead (id, campaign_id, organization_id, score, score_breakdown, first_seen_at, last_scored_at)
                values (?, ?, ?, 0, '[]'::jsonb, now(), '-infinity')
                """, id, campaign, organization);
        return id;
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
