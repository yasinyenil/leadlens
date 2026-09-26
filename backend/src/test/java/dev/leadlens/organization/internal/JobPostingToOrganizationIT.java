package dev.leadlens.organization.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.shared.Uuids;
import java.time.Duration;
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
 * S2-01 end to end: a stored Jobsuche posting becomes the employer's organization, a location at the workplace and a
 * JOB_POSTING signal, through the Modulith event registry like the OSM path.
 */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class JobPostingToOrganizationIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private static final String POSTING = """
            {"refnr": "10001-1000123456-S", "titel": "Fachkraft für Lagerlogistik (m/w/d)",
             "beruf": "Fachkraft - Lagerlogistik", "arbeitgeber": "Rheinlager Krefeld GmbH",
             "aktuelleVeroeffentlichungsdatum": "2026-09-20",
             "arbeitsort": {"plz": "47809", "ort": "Krefeld", "strasse": "Hafenstraße 14",
                            "koordinaten": {"lat": 51.3401, "lon": 6.5912}}}
            """;

    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final JdbcTemplate jdbc;
    private UUID campaignId;

    JobPostingToOrganizationIT(ApplicationEventPublisher events, TransactionTemplate transactions, JdbcTemplate jdbc) {
        this.events = events;
        this.transactions = transactions;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void createCampaign() {
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('JOBSUCHE', ','))
                """, campaignId);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from signal");
        jdbc.update("delete from lead");
        jdbc.update("delete from field_provenance");
        jdbc.update("delete from contact_point");
        jdbc.update("delete from location");
        jdbc.update("delete from organization_alias");
        jdbc.update("delete from organization");
        jdbc.update("delete from raw_document");
        jdbc.update("delete from campaign");
    }

    @Test
    void storedPosting_becomesEmployerWithWorkplaceAndSignal() {
        publish("10001-1000123456-S", POSTING);

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("signal")).isEqualTo(1));

        assertThat(jdbc.queryForObject("select name from organization", String.class))
                .isEqualTo("Rheinlager Krefeld GmbH");
        Map<String, Object> location = jdbc.queryForMap("""
                select street, postal_code, city, geocode_source, st_y(geom::geometry) as lat from location
                """);
        assertThat(location)
                .containsEntry("street", "Hafenstraße 14")
                .containsEntry("postal_code", "47809")
                .containsEntry("city", "Krefeld")
                // the point came from the posting, not from OSM
                .containsEntry("geocode_source", "JOBSUCHE");
        assertThat((Double) location.get("lat")).isEqualTo(51.3401);

        Map<String, Object> signal = jdbc.queryForMap("""
                select s.type, s.title, s.url, s.external_id, s.payload::text as payload,
                       s.organization_id = o.id as belongs
                  from signal s, organization o
                """);
        assertThat(signal)
                .containsEntry("type", "JOB_POSTING")
                .containsEntry("title", "Fachkraft für Lagerlogistik (m/w/d)")
                .containsEntry("url", "https://www.arbeitsagentur.de/jobsuche/jobdetail/10001-1000123456-S")
                .containsEntry("external_id", "10001-1000123456-S")
                .containsEntry("belongs", true);
        assertThat((String) signal.get("payload"))
                .contains("Fachkraft - Lagerlogistik")
                .contains("Krefeld");
        assertThat(jdbc.queryForObject(
                        "select distinct source from field_provenance fp join raw_document d "
                                + "on d.id = fp.raw_document_id",
                        String.class))
                .isEqualTo("JOBSUCHE");
    }

    @Test
    void samePostingSeenAgain_staysOneSignal() {
        publish("10001-1000123456-S", POSTING);
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("signal")).isEqualTo(1));

        // the BA republished it with a new title: the source stores a new version, the signal is refreshed
        publish("10001-1000123456-S", POSTING.replace("Fachkraft für Lagerlogistik", "Lagerlogistiker"));

        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(jdbc.queryForObject("select title from signal", String.class))
                        .startsWith("Lagerlogistiker"));
        assertThat(count("signal")).isEqualTo(1);
        assertThat(count("organization")).isEqualTo(1);
    }

    @Test
    void twoPostingsOfOneEmployer_areTwoSignalsOnOneOrganization() {
        publish("10001-1000123456-S", POSTING);
        publish(
                "10001-1000999999-S",
                POSTING.replace("10001-1000123456-S", "10001-1000999999-S")
                        .replace("Fachkraft für Lagerlogistik", "Staplerfahrer"));

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("signal")).isEqualTo(2));
        assertThat(count("organization")).isEqualTo(1);
    }

    @Test
    void sameEmployerAtAnotherBranchFarAway_staysASeparateOrganizationForNow() {
        publish("10001-1000123456-S", POSTING);
        // Krefeld and Köln are 50 km apart: rule 4 needs 200 m, and deciding whether this is one company with two
        // sites is the review queue of S2-05
        publish(
                "10001-1000555555-S",
                POSTING.replace("10001-1000123456-S", "10001-1000555555-S")
                        .replace("\"lat\": 51.3401, \"lon\": 6.5912", "\"lat\": 50.9375, \"lon\": 6.9603"));

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("signal")).isEqualTo(2));
        assertThat(count("organization")).isEqualTo(2);
    }

    @Test
    void osmCompanyAndItsPostingAtTheSameSite_areOneOrganization() {
        // OSM has the gate sign, the posting the legal name: similar enough, and the same place (rule 4)
        transactions.executeWithoutResult(status -> {
            UUID documentId = Uuids.v7();
            String element = """
                    {"type":"node","id":7,"lat":51.3402,"lon":6.5913,"tags":{"name":"Rheinlager Krefeld"}}
                    """;
            jdbc.update("""
                    insert into raw_document (id, source, external_id, content_type, content, content_hash, fetched_at)
                    values (?, 'OSM', 'node/7', 'application/json', ?, md5(?), now())
                    """, documentId, element, element);
            events.publishEvent(new RawDocumentStored(documentId, campaignId, SourceType.OSM, "node/7"));
        });
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(1));

        publish("10001-1000123456-S", POSTING);

        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("signal")).isEqualTo(1));
        assertThat(count("organization")).isEqualTo(1);
    }

    @Test
    void agencyPosting_flagsTheEmployerAndCreatesNoSignal() {
        publish("10001-1000777777-S", """
                {"refnr": "10001-1000777777-S", "titel": "Lagerhelfer (m/w/d) in Arbeitnehmerüberlassung",
                 "arbeitgeber": "Nord Personal GmbH",
                 "arbeitsort": {"plz": "47809", "ort": "Krefeld", "koordinaten": {"lat": 51.33, "lon": 6.56}}}
                """);
        // an ordinary posting after it proves the listener got past the agency one
        publish("10001-1000123456-S", POSTING);

        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(2));
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("signal")).isEqualTo(1));

        assertThat(jdbc.queryForObject(
                        "select is_staffing_agency from organization where name = 'Nord Personal GmbH'", Boolean.class))
                .isTrue();
        assertThat(jdbc.queryForObject(
                        "select is_staffing_agency from organization where name = 'Rheinlager Krefeld GmbH'",
                        Boolean.class))
                .isFalse();
        Map<String, Object> proof =
                jdbc.queryForMap("select method, evidence from field_provenance where field = 'is_staffing_agency'");
        assertThat(proof)
                .containsEntry("method", "RULE")
                .containsEntry("evidence", "Lagerhelfer (m/w/d) in Arbeitnehmerüberlassung");
    }

    @Test
    void laterPostingOfAFlaggedAgency_withoutTheWording_isStillNoSignal() {
        publish("10001-1000777777-S", """
                {"refnr": "10001-1000777777-S", "titel": "Lagerhelfer in Zeitarbeit", "arbeitgeber": "Nord Personal GmbH",
                 "arbeitsort": {"plz": "47809", "ort": "Krefeld", "koordinaten": {"lat": 51.33, "lon": 6.56}}}
                """);
        await().atMost(TIMEOUT)
                .untilAsserted(() -> assertThat(count("organization")).isEqualTo(1));

        publish("10001-1000888888-S", """
                {"refnr": "10001-1000888888-S", "titel": "Staplerfahrer (m/w/d)", "arbeitgeber": "Nord Personal GmbH",
                 "arbeitsort": {"plz": "47809", "ort": "Krefeld", "koordinaten": {"lat": 51.33, "lon": 6.56}}}
                """);
        publish("10001-1000123456-S", POSTING);

        // wait until the second agency posting has really been processed (its location was proved), not just queued
        await().atMost(TIMEOUT)
                .untilAsserted(() ->
                        assertThat(jdbc.queryForObject("""
                        select count(*) from field_provenance fp join raw_document d on d.id = fp.raw_document_id
                         where d.external_id = '10001-1000888888-S'
                        """, Integer.class)).isPositive());
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("signal")).isEqualTo(1));
        assertThat(jdbc.queryForObject(
                        "select o.name from signal s join organization o on o.id = s.organization_id", String.class))
                .isEqualTo("Rheinlager Krefeld GmbH");
    }

    @Test
    void postingWithoutEmployer_createsNothing() {
        publish("10001-1000000000-S", """
                {"refnr": "10001-1000000000-S", "titel": "Lagerhelfer", "arbeitgeber": ""}
                """);
        publish("10001-1000123456-S", POSTING);

        // the second one proves the listener ran past the first
        await().atMost(TIMEOUT).untilAsserted(() -> assertThat(count("signal")).isEqualTo(1));
        assertThat(count("organization")).isEqualTo(1);
    }

    private void publish(String refnr, String json) {
        transactions.executeWithoutResult(status -> {
            UUID documentId = Uuids.v7();
            jdbc.update("""
                    insert into raw_document (id, source, external_id, content_type, content, content_hash, fetched_at)
                    values (?, 'JOBSUCHE', ?, 'application/json', ?, md5(?), now())
                    """, documentId, refnr, json, json);
            events.publishEvent(new RawDocumentStored(documentId, campaignId, SourceType.JOBSUCHE, refnr));
        });
    }

    private Integer count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
