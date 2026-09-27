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
 * S1-05 end to end: a stored OSM document becomes an organization with its location, contacts and provenance, through
 * the Modulith event registry.
 *
 * <p>The listener runs asynchronously after the publishing transaction commits, so the assertions wait for it.
 */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class OsmToOrganizationIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final JdbcTemplate jdbc;
    private UUID campaignId;

    OsmToOrganizationIT(ApplicationEventPublisher events, TransactionTemplate transactions, JdbcTemplate jdbc) {
        this.events = events;
        this.transactions = transactions;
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

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from field_provenance");
        jdbc.update("delete from contact_point");
        jdbc.update("delete from location");
        jdbc.update("delete from organization_alias");
        jdbc.update("delete from organization");
        jdbc.update("delete from raw_document");
        jdbc.update("delete from campaign");
    }

    @Test
    void storedOsmDocument_withFullTags_becomesAnOrganizationWithLocationAndContacts() {
        publish("node/1", """
                {"type":"node","id":1,"lat":51.3401,"lon":6.5912,"tags":{
                  "name":"Rheinlager Krefeld GmbH","industrial":"warehouse",
                  "addr:street":"Hafenstraße","addr:housenumber":"12","addr:postcode":"47809","addr:city":"Krefeld",
                  "website":"https://www.rheinlager-krefeld-gmbh.de","phone":"02151 123456"}}
                """);

        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(1));

        Map<String, Object> organization = jdbc.queryForMap("select name, name_normalized, domain from organization");
        assertThat(organization)
                .containsEntry("name", "Rheinlager Krefeld GmbH")
                .containsEntry("name_normalized", "rheinlager krefeld")
                .containsEntry("domain", "rheinlager-krefeld-gmbh.de");

        Map<String, Object> location = jdbc.queryForMap("""
                select street, postal_code, city, geocode_source, osm_id,
                       st_y(geom::geometry) as lat, st_x(geom::geometry) as lon
                  from location
                """);
        assertThat(location)
                .containsEntry("street", "Hafenstraße 12")
                .containsEntry("postal_code", "47809")
                .containsEntry("city", "Krefeld")
                .containsEntry("geocode_source", "OSM")
                .containsEntry("osm_id", "node/1");
        assertThat((Double) location.get("lat")).isEqualTo(51.3401);

        assertThat(jdbc.queryForList("select type || ' ' || value from contact_point order by 1", String.class))
                .containsExactly("PHONE +492151123456", "WEBSITE https://www.rheinlager-krefeld-gmbh.de");
    }

    @Test
    void storedOsmDocument_everyField_getsAProvenanceRowPointingAtTheDocument() {
        UUID documentId = publish("node/2", """
                {"type":"node","id":2,"lat":51.34,"lon":6.59,"tags":{"name":"Muster Logistik GmbH",
                 "addr:city":"Krefeld","website":"https://muster-logistik-krefeld.de","phone":"+49 2151 99"}}
                """);

        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(1));

        List<String> fields = jdbc.queryForList(
                "select field from field_provenance where raw_document_id = ? order by field",
                String.class,
                documentId);
        assertThat(fields).contains("name", "domain", "location", "website");
        assertThat(jdbc.queryForList("select distinct method from field_provenance", String.class))
                .containsExactly("SOURCE_FIELD");
    }

    @Test
    void twoElementsSharingADomain_areTheSameOrganization() {
        // entity resolution rule 2 (docs/09 §5): a depot and its head office are one company
        publish("node/3", """
                {"type":"node","id":3,"lat":51.34,"lon":6.59,"tags":{"name":"Rheinlager Krefeld GmbH",
                 "website":"https://www.rheinlager-krefeld-gmbh.de"}}
                """);
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(1));

        publish("node/4", """
                {"type":"node","id":4,"lat":51.45,"lon":6.74,"tags":{"name":"Rheinlager Lager Duisburg",
                 "website":"https://rheinlager-krefeld-gmbh.de/duisburg"}}
                """);

        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("location")).isEqualTo(2));
        assertThat(count("organization"))
                .as("the domain matched, so no second company")
                .isEqualTo(1);
        assertThat(jdbc.queryForList("select alias from organization_alias", String.class))
                .as("the other name is kept as an alias")
                .contains("Rheinlager Lager Duisburg");
    }

    @Test
    void twoElementsWithDifferentDomains_stayTwoOrganizations() {
        publish("node/5", """
                {"type":"node","id":5,"lat":51.34,"lon":6.59,"tags":{"name":"Rheinlager Krefeld GmbH",
                 "website":"https://www.rheinlager-krefeld-gmbh.de"}}
                """);
        publish("node/6", """
                {"type":"node","id":6,"lat":51.45,"lon":6.74,"tags":{"name":"Ruhr Logistik GmbH",
                 "website":"https://ruhr-logistik-duisburg.de"}}
                """);

        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(2));
    }

    @Test
    void storedOsmDocument_withoutAName_isIgnored() {
        publish("way/7", """
                {"type":"way","id":7,"center":{"lat":51.2,"lon":6.7},"tags":{"building":"warehouse"}}
                """);

        // nothing to assert but the absence, so give the listener a moment to prove it does nothing
        await().during(Duration.ofSeconds(2))
                .atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isZero());
    }

    /** The website path is covered by WebsiteToOrganizationIT; here it only has to stay harmless. */
    @Test
    void websiteDocumentWithoutCleanText_yieldsNothing() {
        transactions.executeWithoutResult(status -> {
            UUID documentId = insertDocument("https://example.de/impressum", "text/html", "<html>Impressum</html>");
            events.publishEvent(
                    new RawDocumentStored(documentId, campaignId, SourceType.WEBSITE, "https://example.de"));
        });

        await().during(Duration.ofSeconds(2))
                .atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isZero());
    }

    @Test
    void twoWindFarmsOfOneOperator_becomeOneOrganizationWithTwoLocations() {
        publish("way/701", """
                {"type":"way","id":701,"center":{"lat":51.95,"lon":7.62},"tags":{
                  "power":"plant","plant:source":"wind","name":"Windpark Hohe Heide",
                  "operator":"Stadtwerke Münster GmbH"}}
                """);
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(1));

        // 40 km away, no domain, no register entry, no phone: only the operator's name ties the two together
        publish("way/702", """
                {"type":"way","id":702,"center":{"lat":52.2,"lon":7.9},"tags":{
                  "power":"plant","plant:source":"wind","operator":"Stadtwerke Münster GmbH"}}
                """);

        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("location")).isEqualTo(2));
        assertThat(count("organization")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select name from organization", String.class))
                .isEqualTo("Stadtwerke Münster GmbH");
    }

    @Test
    void operatorWhoseNameTwoCompaniesShare_isNotGuessed() {
        // two unrelated firms with the same name, which the law allows in different towns (§ 30 HGB)
        publish("node/801", """
                {"type":"node","id":801,"lat":51.2,"lon":6.7,"tags":{"name":"Sonnenfeld Energie GmbH",
                  "office":"energy_supplier","website":"https://sonnenfeld-duesseldorf.de"}}
                """);
        publish("node/802", """
                {"type":"node","id":802,"lat":52.5,"lon":13.4,"tags":{"name":"Sonnenfeld Energie GmbH",
                  "office":"energy_supplier","website":"https://sonnenfeld-berlin.de"}}
                """);
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(2));

        publish("way/803", """
                {"type":"way","id":803,"center":{"lat":51.4,"lon":7.0},"tags":{
                  "power":"plant","plant:source":"solar","operator":"Sonnenfeld Energie GmbH"}}
                """);

        // which of the two runs the park is unknowable from OSM, so it becomes a third record for review
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(3));
    }

    // --- helpers ---------------------------------------------------------------

    /**
     * Publishes inside a transaction, the way collection does. An {@code @ApplicationModuleListener} only runs after a
     * commit, so an event published without a transaction would silently go nowhere.
     */
    private UUID publish(String externalId, String elementJson) {
        return transactions.execute(status -> {
            UUID documentId = insertDocument(externalId, "application/json", elementJson);
            events.publishEvent(new RawDocumentStored(documentId, campaignId, SourceType.OSM, externalId));
            return documentId;
        });
    }

    private UUID insertDocument(String externalId, String contentType, String content) {
        UUID id = Uuids.v7();
        jdbc.update(
                """
                insert into raw_document (id, source, external_id, content_type, content, content_hash, fetched_at)
                values (?, ?, ?, ?, ?, md5(?), now())
                """,
                id,
                contentType.equals("application/json") ? "OSM" : "WEBSITE",
                externalId,
                contentType,
                content,
                content);
        return id;
    }

    private Integer count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
