package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.compliance.SuppressionKeys;
import dev.leadlens.compliance.SuppressionKind;
import dev.leadlens.shared.Uuids;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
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
 * S3-02: the CSV export of a campaign's leads, with the suppression list applied, as a spreadsheet would read it.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class LeadExportIT {

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;
    private UUID campaignId;
    private UUID rheinlager;
    private UUID suppressed;

    LeadExportIT(MockMvcTester mvc, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void seed() {
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaignId);

        rheinlager =
                organization("Rheinlager Krefeld GmbH", "rheinlager.example", "Hafenstraße 12", "47809", "Krefeld");
        contact(rheinlager, "PHONE", "+492151555123");
        contact(rheinlager, "PHONE", "+492151555999");
        contact(rheinlager, "EMAIL", "info@rheinlager.example");
        contact(rheinlager, "EMAIL", "max.muster@rheinlager.example");
        contact(rheinlager, "WEBSITE", "https://www.rheinlager.example");
        person(rheinlager, "Max Muster", "Geschäftsführer");
        person(rheinlager, "Erika Beispiel", "Prokuristin");
        provenance(rheinlager, "OSM");
        provenance(rheinlager, "WEBSITE");
        lead(rheinlager, 74, "QUALIFIED");

        UUID formula = organization("=HYPERLINK(\"http://evil\")", null, null, "40210", "Düsseldorf");
        lead(formula, 30, "NEW");

        suppressed = organization("Kein Kontakt GmbH", "kein-kontakt.example", null, "50667", "Köln");
        lead(suppressed, 90, "NEW");

        suppress(SuppressionKind.DOMAIN, "www.KEIN-KONTAKT.example");
        suppress(SuppressionKind.PHONE, "+49 2151 555999");
        suppress(SuppressionKind.EMAIL, "Max.Muster@rheinlager.example");
        suppress(SuppressionKind.PERSON_NAME_ORG, SuppressionKeys.person("Max Muster", rheinlager));
    }

    @Test
    void export_campaign_isAnExcelFileWithTheSuppressionListApplied() throws Exception {
        MvcTestResult result = export("");

        assertThat(result).hasStatusOk();
        assertThat(result.getResponse().getContentType()).startsWith("text/csv");
        assertThat(result.getResponse().getHeader("Content-Disposition"))
                .contains("attachment")
                .contains("leads-warehouse-nrw-");
        assertThat(result.getResponse().getHeader("X-LeadLens-Suppressed")).isEqualTo("1");
        assertThat(result.getResponse().getHeader("X-LeadLens-Rows")).isEqualTo("2");

        String body = new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(body).startsWith("﻿Company;");
        List<CSVRecord> rows = parse(body);
        assertThat(rows)
                .extracting(r -> r.get("Company"))
                .containsExactly("Rheinlager Krefeld GmbH", "'=HYPERLINK(\"http://evil\")");

        CSVRecord first = rows.getFirst();
        assertThat(first.get("Street")).isEqualTo("Hafenstraße 12");
        assertThat(first.get("City")).isEqualTo("Krefeld");
        assertThat(first.get("Website")).isEqualTo("https://www.rheinlager.example");
        assertThat(first.get("Phone")).isEqualTo("+49 2151 555123");
        assertThat(first.get("Email")).isEqualTo("info@rheinlager.example");
        assertThat(first.get("Contact persons")).isEqualTo("Erika Beispiel (Prokuristin)");
        assertThat(first.get("Score")).isEqualTo("74");
        assertThat(first.get("Status")).isEqualTo("QUALIFIED");
        assertThat(first.get("Sources")).isEqualTo("OpenStreetMap contributors (ODbL); Company website");
    }

    @Test
    void export_writesAnExportEntryIntoEveryExportedLead() {
        export("");

        assertThat(jdbc.queryForList("""
                select l.organization_id from lead_activity a join lead l on l.id = a.lead_id
                 where a.type = 'EXPORT' and a.created_by = 'admin'
                """, UUID.class)).hasSize(2).doesNotContain(suppressed);
    }

    @Test
    void export_filter_isTheListsFilter() throws Exception {
        MvcTestResult result = export("?status=QUALIFIED");

        List<CSVRecord> rows = parse(new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8));
        assertThat(rows).extracting(r -> r.get("Company")).containsExactly("Rheinlager Krefeld GmbH");
    }

    @Test
    void export_unknownCampaign_isNotFound() {
        assertThat(mvc.get().uri("/api/v1/campaigns/{id}/leads.csv", Uuids.v7()).exchange())
                .hasStatus(404);
    }

    private MvcTestResult export(String query) {
        return mvc.get()
                .uri("/api/v1/campaigns/" + campaignId + "/leads.csv" + query)
                .exchange();
    }

    private static List<CSVRecord> parse(String body) throws Exception {
        CSVFormat format = CSVFormat.EXCEL
                .builder()
                .setDelimiter(';')
                .setHeader()
                .setSkipHeaderRecord(true)
                .get();
        return format.parse(new StringReader(body.substring(1))).getRecords();
    }

    private UUID organization(String name, String domain, String street, String postalCode, String city) {
        UUID id = Uuids.v7();
        jdbc.update(
                "insert into organization (id, name, name_normalized, domain) values (?, ?, lower(?), ?)",
                id,
                name,
                name,
                domain);
        jdbc.update("""
                insert into location (id, organization_id, kind, street, postal_code, city, country_code)
                values (?, ?, 'HQ', ?, ?, ?, 'DE')
                """, Uuids.v7(), id, street, postalCode, city);
        return id;
    }

    private void contact(UUID organization, String type, String value) {
        jdbc.update("""
                insert into contact_point (id, organization_id, type, value, is_generic)
                values (?, ?, ?, ?, ?)
                """, Uuids.v7(), organization, type, value, !value.startsWith("max."));
    }

    private void person(UUID organization, String name, String role) {
        jdbc.update("""
                insert into person (id, organization_id, full_name, role, last_confirmed_at)
                values (?, ?, ?, ?, now())
                """, Uuids.v7(), organization, name, role);
    }

    private void provenance(UUID organization, String source) {
        UUID document = Uuids.v7();
        jdbc.update("""
                insert into raw_document (id, source, external_id, content_type, content, content_hash, fetched_at)
                values (?, ?, ?, 'application/json', '{}', md5(?), now())
                """, document, source, source + organization, document.toString());
        jdbc.update("""
                insert into field_provenance (id, entity_type, entity_id, field, raw_document_id, method, observed_at)
                values (?, 'organization', ?, 'name', ?, 'SOURCE_FIELD', now())
                """, Uuids.v7(), organization, document);
    }

    private void lead(UUID organization, int score, String status) {
        jdbc.update("""
                insert into lead (id, campaign_id, organization_id, score, score_breakdown, status,
                                  first_seen_at, last_scored_at)
                values (?, ?, ?, ?, '[]'::jsonb, ?, now(), now())
                """, Uuids.v7(), campaignId, organization, score, status);
    }

    private void suppress(SuppressionKind kind, String value) {
        jdbc.update(
                "insert into suppression_entry (id, kind, value_hash, reason) values (?, ?, ?, 'objection')",
                Uuids.v7(),
                kind.name(),
                SuppressionKeys.hash(kind, value));
    }
}
