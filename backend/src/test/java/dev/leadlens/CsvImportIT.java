package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import dev.leadlens.shared.Uuids;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * S2-10: a CSV list uploaded through the API becomes organizations and leads through the same pipeline as OSM.
 * The file is written the way German Excel saves it: Windows-1252, semicolons, a quoted cell with a semicolon.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "admin")
class CsvImportIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String MAPPING = """
            {"name": "Firma", "street": "Straße", "postalCode": "PLZ", "city": "Ort", "phone": "Telefon",
             "website": "Internet"}
            """;
    private static final String EXHIBITORS = """
            Firma;Straße;PLZ;Ort;Telefon;Internet;Halle
            Rheinlager Krefeld GmbH;Hafenstraße 12;47809;Krefeld;02151 555123;www.rheinlager.example;A3
            "Kölner Kühlhaus; Logistik AG";Industriestraße 5;50735;Köln;0221 998877;;B1
            ;Ohne Namen 1;40210;Düsseldorf;;;C2
            """;

    private final MockMvcTester mvc;
    private final JdbcTemplate jdbc;
    private UUID campaignId;

    CsvImportIT(MockMvcTester mvc, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void createCampaign() {
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM', ','))
                """, campaignId);
    }

    @Test
    void importCsv_excelFile_becomesOrganizationsAndLeads() {
        MvcTestResult result = upload(EXHIBITORS.getBytes(Charset.forName("windows-1252")), MAPPING);

        assertThat(result).hasStatus(201);
        assertThat(result).bodyJson().extractingPath("$.rowsTotal").isEqualTo(3);
        assertThat(result).bodyJson().extractingPath("$.rowsStored").isEqualTo(2);
        assertThat(result).bodyJson().extractingPath("$.rowsSkipped").isEqualTo(1);
        assertThat(result).bodyJson().extractingPath("$.errors[0]").isEqualTo("Row 4: no company name");
        assertThat(result).bodyJson().extractingPath("$.delimiter").isEqualTo(";");
        assertThat(result).bodyJson().extractingPath("$.encoding").isEqualTo("windows-1252");

        await().atMost(TIMEOUT).until(() -> count("lead") == 2);
        assertThat(jdbc.queryForList("select name from organization order by name", String.class))
                .containsExactly("Kölner Kühlhaus; Logistik AG", "Rheinlager Krefeld GmbH");
        assertThat(jdbc.queryForObject(
                        "select postal_code || ' ' || city from location l join organization o on o.id = l.organization_id"
                                + " where o.name = 'Rheinlager Krefeld GmbH'",
                        String.class))
                .isEqualTo("47809 Krefeld");
        assertThat(jdbc.queryForList(
                        "select value from contact_point where type in ('PHONE', 'WEBSITE') order by value",
                        String.class))
                .containsExactlyInAnyOrder("+49221998877", "+492151555123", "https://www.rheinlager.example");
        assertThat(jdbc.queryForObject(
                        "select evidence from field_provenance p join organization o on o.id = p.entity_id"
                                + " where o.name = 'Rheinlager Krefeld GmbH' and p.field = 'name'",
                        String.class))
                .isEqualTo("LogiMAT 2026, row 2");
    }

    @Test
    void importCsv_sameListTwice_storesNothingTheSecondTime() {
        byte[] file = EXHIBITORS.getBytes(StandardCharsets.UTF_8);
        upload(file, MAPPING);

        MvcTestResult again = upload(file, MAPPING);

        assertThat(again).bodyJson().extractingPath("$.rowsStored").isEqualTo(0);
        assertThat(again).bodyJson().extractingPath("$.rowsUnchanged").isEqualTo(2);
        assertThat(again).bodyJson().extractingPath("$.encoding").isEqualTo("UTF-8");
    }

    @Test
    void importCsv_mappedColumnMissing_isRejectedWithTheColumnsOfTheFile() {
        MvcTestResult result = upload(EXHIBITORS.getBytes(StandardCharsets.UTF_8), "{\"name\": \"Unternehmen\"}");

        assertThat(result).hasStatus(400);
        assertThat(result)
                .bodyJson()
                .extractingPath("$.detail")
                .asString()
                .contains("Unternehmen", "Firma, Straße, PLZ");
        assertThat(count("csv_import")).isZero();
        assertThat(count("raw_document")).isZero();
    }

    @Test
    void importCsv_withoutNameMapping_isRejected() {
        MvcTestResult result = upload(EXHIBITORS.getBytes(StandardCharsets.UTF_8), "{\"city\": \"Ort\"}");

        assertThat(result).hasStatus(400);
        assertThat(result).bodyJson().extractingPath("$.detail").asString().contains("company name");
    }

    @Test
    void importCsv_unknownCampaign_isNotFound() {
        campaignId = Uuids.v7();

        assertThat(upload(EXHIBITORS.getBytes(StandardCharsets.UTF_8), MAPPING)).hasStatus(404);
    }

    @Test
    void getAndList_returnTheImport() {
        MvcTestResult created = upload(EXHIBITORS.getBytes(StandardCharsets.UTF_8), MAPPING);
        String id = created.getResponse().getHeader("Location").replace("/api/v1/imports/", "");

        assertThat(mvc.get().uri("/api/v1/imports/{id}", id).exchange())
                .bodyJson()
                .extractingPath("$.sourceLabel")
                .isEqualTo("LogiMAT 2026");
        assertThat(mvc.get().uri("/api/v1/campaigns/{id}/imports", campaignId).exchange())
                .bodyJson()
                .extractingPath("$[*].id")
                .asArray()
                .containsExactly(id);
    }

    private MvcTestResult upload(byte[] content, String mapping) {
        return mvc.post()
                .uri("/api/v1/imports/csv")
                .multipart()
                .file(new MockMultipartFile("file", "logimat-2026.csv", "text/csv", content))
                .param("campaignId", campaignId.toString())
                .param("sourceLabel", "LogiMAT 2026")
                .param("mapping", mapping)
                .with(csrf())
                .exchange();
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
