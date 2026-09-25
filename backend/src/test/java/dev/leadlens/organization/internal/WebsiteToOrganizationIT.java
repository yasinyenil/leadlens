package dev.leadlens.organization.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.shared.Uuids;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * S1-08 end to end: a crawled Impressum becomes the legal identity of a company.
 *
 * <p>Runs with the fake LLM profile, which answers with an empty extraction. That is deliberate: it shows that the
 * rules alone carry the Impressum, and that the entity resolution, the source priority and the provenance work
 * without the model being right about anything. What the model adds on top is measured by {@code extractionEval}.
 */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class WebsiteToOrganizationIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String URL = "https://rheinlager-krefeld.de/impressum";

    private static final String IMPRESSUM = """
            Impressum
            Angaben gemäß § 5 DDG
            Rheinlager GmbH & Co. KG
            Hafenstraße 14
            47809 Krefeld
            Vertreten durch: Anna Bergmann und Dr. Tobias Klein
            Registergericht: Amtsgericht Krefeld
            Registernummer: HRB 12345
            Umsatzsteuer-Identifikationsnummer: DE123456788
            Telefon: +49 2151 555123
            E-Mail: info@rheinlager-krefeld.de
            """;

    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final JdbcTemplate jdbc;
    private UUID campaignId;

    WebsiteToOrganizationIT(ApplicationEventPublisher events, TransactionTemplate transactions, JdbcTemplate jdbc) {
        this.events = events;
        this.transactions = transactions;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void createCampaign() {
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('WEBSITE', ','))
                """, campaignId);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from field_provenance");
        jdbc.update("delete from contact_point");
        jdbc.update("delete from person");
        jdbc.update("delete from location");
        jdbc.update("delete from organization_alias");
        jdbc.update("delete from organization");
        jdbc.update("delete from raw_document");
        jdbc.update("delete from crawled_domain");
        jdbc.update("delete from campaign");
    }

    @Test
    void crawledImpressum_becomesAnOrganizationWithItsLegalIdentity() {
        publishWebsite(URL, IMPRESSUM);

        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(1));

        Map<String, Object> organization = jdbc.queryForMap(
                "select name, legal_form, register_court, register_number, vat_id, domain from organization");
        assertThat(organization)
                .containsEntry("name", "Rheinlager GmbH & Co. KG")
                .containsEntry("legal_form", "GmbH & Co. KG")
                .containsEntry("register_court", "Amtsgericht Krefeld")
                .containsEntry("register_number", "HRB 12345")
                .containsEntry("vat_id", "DE123456788")
                .containsEntry("domain", "rheinlager-krefeld.de");
    }

    @Test
    void crawledImpressum_recordsTheManagingDirectorsWithTheirRole() {
        publishWebsite(URL, IMPRESSUM);

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("person")).isEqualTo(2));

        List<Map<String, Object>> people = jdbc.queryForList("select full_name, role from person order by full_name");
        assertThat(people)
                .extracting(person -> person.get("full_name"))
                .containsExactly("Anna Bergmann", "Dr. Tobias Klein");
        assertThat(people).allSatisfy(person -> assertThat(person.get("role")).isEqualTo("Geschäftsführer"));
    }

    @Test
    void crawledImpressum_provenanceCarriesTheQuoteItCameFrom() {
        publishWebsite(URL, IMPRESSUM);

        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(1));

        Map<String, Object> provenance =
                jdbc.queryForMap("select method, evidence from field_provenance where field = 'register_number'");
        assertThat(provenance).containsEntry("method", "LLM").containsEntry("evidence", "Registernummer: HRB 12345");
    }

    @Test
    void impressumAfterAnOsmSighting_takesOverTheNameAndKeepsTheOldOneAsAnAlias() {
        publishOsm("node/1", """
                {"type":"node","id":1,"lat":51.34,"lon":6.59,"tags":{
                  "name":"Rheinlager Krefeld","industrial":"warehouse",
                  "website":"https://rheinlager-krefeld.de"}}
                """);
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(1));

        publishWebsite(URL, IMPRESSUM);

        // rule 2 of docs/09 §5 matches on the domain, so this is the same company, not a second one
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(jdbc.queryForObject("select name from organization", String.class))
                        .isEqualTo("Rheinlager GmbH & Co. KG"));
        assertThat(count("organization")).isEqualTo(1);
        assertThat(jdbc.queryForList("select alias from organization_alias", String.class))
                .contains("Rheinlager Krefeld");
    }

    @Test
    void osmSightingAfterAnImpressum_doesNotOverwriteTheRegisteredName() {
        publishWebsite(URL, IMPRESSUM);
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(1));

        publishOsm("node/1", """
                {"type":"node","id":1,"lat":51.34,"lon":6.59,"tags":{
                  "name":"Rheinlager Krefeld","industrial":"warehouse",
                  "website":"https://rheinlager-krefeld.de"}}
                """);

        // The OSM element carries coordinates but no address, and the Impressum an address but no coordinates, so
        // there is nothing that proves they are the same place: two locations is the honest answer until the
        // entity resolution of S2-05 can weigh distance and address against each other.
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("location")).isEqualTo(2));

        // OSM ranks below the Impressum, so the sign at the gate becomes an alias instead of the name
        assertThat(jdbc.queryForObject("select name from organization", String.class))
                .isEqualTo("Rheinlager GmbH & Co. KG");
        assertThat(jdbc.queryForList("select alias from organization_alias", String.class))
                .contains("Rheinlager Krefeld");
    }

    @Test
    void secondImpressumWithTheSameRegisterEntry_findsTheSameCompany() {
        publishWebsite(URL, IMPRESSUM);
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(1));

        // a different domain, so only rule 1 (the register entry) can match
        publishWebsite("https://rheinlager-logistik.de/impressum", IMPRESSUM.replace("Impressum", "Impressum "));

        await().during(Duration.ofSeconds(2))
                .atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(1));
    }

    @Test
    void crawledCareersPage_isNotRunThroughTheModel() {
        publishWebsite(
                "https://rheinlager-krefeld.de/karriere",
                "Wir suchen Staplerfahrer und eine Schichtleitung für die Nachtschicht in Krefeld.");

        await().during(Duration.ofSeconds(2))
                .atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isZero());
    }

    // --- helpers ---------------------------------------------------------------

    /** Publishes inside a transaction, the way the crawler does: the listener only runs after a commit. */
    private void publishWebsite(String url, String cleanText) {
        transactions.executeWithoutResult(status -> {
            UUID documentId = insertDocument(SourceType.WEBSITE, url, url, "text/html", "<html></html>", cleanText);
            events.publishEvent(new RawDocumentStored(documentId, campaignId, SourceType.WEBSITE, url));
        });
    }

    private void publishOsm(String externalId, String elementJson) {
        transactions.executeWithoutResult(status -> {
            UUID documentId = insertDocument(SourceType.OSM, externalId, null, "application/json", elementJson, null);
            events.publishEvent(new RawDocumentStored(documentId, campaignId, SourceType.OSM, externalId));
        });
    }

    private UUID insertDocument(
            SourceType source, String externalId, String url, String contentType, String content, String cleanText) {
        UUID id = Uuids.v7();
        jdbc.update("""
                insert into raw_document (id, source, external_id, url, content_type, content, clean_text,
                                          content_hash, fetched_at)
                values (?, ?, ?, ?, ?, ?, ?, md5(?), now())
                """, id, source.name(), externalId, url, contentType, content, cleanText, externalId);
        return id;
    }

    private Integer count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
