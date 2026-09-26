package dev.leadlens.organization.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.shared.Uuids;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * S2-05: the review queue's merge candidates and the merge itself, through the API. Two sites of one company in the
 * same city, 4 km apart, are too far for rule 4 and similar enough for rule 5, so a person decides.
 */
@Tag("integration")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@WithMockUser
class MergeIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final MockMvcTester mvc;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final JdbcTemplate jdbc;
    private UUID campaignId;

    MergeIT(MockMvcTester mvc, ApplicationEventPublisher events, TransactionTemplate transactions, JdbcTemplate jdbc) {
        this.mvc = mvc;
        this.events = events;
        this.transactions = transactions;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void createCampaign() {
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('OSM,JOBSUCHE', ','))
                """, campaignId);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {
            "merge_candidate",
            "lead_activity",
            "lead",
            "signal",
            "field_provenance",
            "contact_point",
            "location",
            "person",
            "organization_alias",
            "organization",
            "raw_document",
            "campaign"
        }) {
            jdbc.update("delete from " + table);
        }
    }

    @Test
    void mergeCandidate_twoSitesInOneCity_mergesIntoTheOlderOrganization() {
        UUID main = sighting(
                SourceType.OSM, "node/1", osm(1, 51.3401, 6.5912, "Rheinlager Krefeld GmbH", "+49 2151 555123"));
        UUID second = sighting(SourceType.JOBSUCHE, "R-1", posting("R-1", "Rheinlager Krefeld GmbH", 51.315, 6.56));
        UUID older = organizationOf(main);
        UUID newer = organizationOf(second);
        assertThat(newer).isNotEqualTo(older);
        await().atMost(TIMEOUT).until(() -> leads() == 2);

        MvcTestResult queue = mvc.get().uri("/api/v1/review/merge-candidates").exchange();
        assertThat(queue).hasStatusOk();
        assertThat(queue).bodyJson().extractingPath("$[0].rule").isEqualTo("NAME_CITY");
        assertThat(queue).bodyJson().extractingPath("$[0].reason").asString().contains("Krefeld");
        assertThat(queue)
                .bodyJson()
                .extractingPath("$[*].left.phones[*]")
                .asArray()
                .containsExactly("+492151555123");
        assertThat(queue)
                .bodyJson()
                .extractingPath("$[0].right.sources")
                .asArray()
                .containsExactly("JOBSUCHE");
        UUID candidate = candidateId();

        MvcTestResult merged = mvc.post()
                .uri("/api/v1/review/merge-candidates/{id}:merge", candidate)
                .with(csrf())
                .exchange();

        assertThat(merged).hasStatusOk();
        assertThat(merged).bodyJson().extractingPath("$.survivorId").isEqualTo(older.toString());
        assertThat(jdbc.queryForObject("select merged_into from organization where id = ?", UUID.class, newer))
                .isEqualTo(older);
        assertThat(count("location", older)).isEqualTo(2);
        assertThat(count("signal", older)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                        "select count(*) from field_provenance where entity_type = 'organization' and entity_id = ?",
                        Integer.class,
                        newer))
                .isZero();
        await().atMost(TIMEOUT).until(() -> leads() == 1);
        assertThat(jdbc.queryForObject("select organization_id from lead", UUID.class))
                .isEqualTo(older);

        // an old link to the merged record shows the survivor
        assertThat(mvc.get().uri("/api/v1/organizations/{id}", newer).exchange())
                .bodyJson()
                .extractingPath("$.id")
                .isEqualTo(older.toString());
        // a double click cannot merge twice
        assertThat(mvc.post()
                        .uri("/api/v1/review/merge-candidates/{id}:merge", candidate)
                        .with(csrf())
                        .exchange())
                .hasStatus(409);
        assertThat(mvc.get().uri("/api/v1/review/merge-candidates").exchange())
                .bodyJson()
                .extractingPath("$")
                .asArray()
                .isEmpty();
    }

    @Test
    void merge_betterSourceOnTheNewerRecord_survivorTakesItsNameAndKeepsTheOtherAsAlias() {
        // the posting comes first, so its organization is the older one and survives
        UUID posting = sighting(SourceType.JOBSUCHE, "R-2", posting("R-2", "Rheinlager Krefeld", 51.315, 6.56));
        sighting(SourceType.OSM, "node/4", osm(4, 51.3401, 6.5912, "Rheinlager Krefeld GmbH", null));
        UUID survivor = organizationOf(posting);

        assertThat(mvc.post()
                        .uri("/api/v1/review/merge-candidates/{id}:merge", candidateId())
                        .with(csrf())
                        .exchange())
                .bodyJson()
                .extractingPath("$.survivorId")
                .isEqualTo(survivor.toString());

        // docs/09 §5: OSM outranks Jobsuche, so the survivor now carries the OSM name
        assertThat(jdbc.queryForObject("select name from organization where id = ?", String.class, survivor))
                .isEqualTo("Rheinlager Krefeld GmbH");
        assertThat(jdbc.queryForList(
                        "select alias || '/' || source from organization_alias where organization_id = ?",
                        String.class,
                        survivor))
                .containsExactly("Rheinlager Krefeld/MERGE");
        assertThat(jdbc.queryForObject("""
                        select count(*) from field_provenance
                         where entity_id = ? and field = 'alias' and raw_document_id = ?
                        """, Integer.class, survivor, posting)).isEqualTo(1);
    }

    @Test
    void rejectCandidate_keptApart_isNeverProposedAgain() {
        UUID main = sighting(SourceType.OSM, "node/2", osm(2, 51.3401, 6.5912, "Lagerhaus Krefeld GmbH", null));
        UUID other = sighting(SourceType.OSM, "node/3", osm(3, 51.36, 6.60, "Lagerhaus Krefeld Nord GmbH", null));
        UUID candidate = candidateId();

        assertThat(mvc.post()
                        .uri("/api/v1/review/merge-candidates/{id}:reject", candidate)
                        .with(csrf())
                        .exchange())
                .hasStatus(204);
        // both are seen again, which proposes pairs after every sighting
        sighting(SourceType.OSM, "node/2b", osm(2, 51.3401, 6.5912, "Lagerhaus Krefeld GmbH", null));
        sighting(SourceType.OSM, "node/3b", osm(3, 51.36, 6.60, "Lagerhaus Krefeld Nord GmbH", null));

        assertThat(jdbc.queryForList("select status from merge_candidate", String.class))
                .containsExactly("REJECTED");
        assertThat(mvc.get().uri("/api/v1/review/merge-candidates").exchange())
                .bodyJson()
                .extractingPath("$")
                .asArray()
                .isEmpty();
        assertThat(organizationOf(main)).isNotEqualTo(organizationOf(other));
    }

    @Test
    void mergeCandidate_unknownId_isNotFound() {
        assertThat(mvc.post()
                        .uri("/api/v1/review/merge-candidates/{id}:merge", Uuids.v7())
                        .with(csrf())
                        .exchange())
                .hasStatus(404);
    }

    // --- helpers ---------------------------------------------------------------

    private UUID candidateId() {
        List<UUID> ids = jdbc.queryForList("select id from merge_candidate where status = 'PENDING'", UUID.class);
        assertThat(ids).hasSize(1);
        return ids.getFirst();
    }

    private int count(String table, UUID organizationId) {
        return jdbc.queryForObject(
                "select count(*) from " + table + " where organization_id = ?", Integer.class, organizationId);
    }

    private int leads() {
        return jdbc.queryForObject("select count(*) from lead", Integer.class);
    }

    private UUID organizationOf(UUID documentId) {
        return jdbc.queryForObject("""
                select distinct entity_id from field_provenance
                 where entity_type = 'organization' and raw_document_id = ?
                """, UUID.class, documentId);
    }

    private UUID sighting(SourceType source, String externalId, String content) {
        UUID documentId = transactions.execute(status -> {
            UUID id = Uuids.v7();
            jdbc.update("""
                    insert into raw_document (id, source, external_id, content_type, content, content_hash, fetched_at)
                    values (?, ?, ?, 'application/json', ?, md5(?), now())
                    """, id, source.name(), externalId, content, content);
            events.publishEvent(new RawDocumentStored(id, campaignId, source, externalId));
            return id;
        });
        await().atMost(TIMEOUT)
                .until(() -> jdbc.queryForObject(
                                "select count(*) from field_provenance where raw_document_id = ?",
                                Integer.class,
                                documentId)
                        > 0);
        return documentId;
    }

    private static String osm(long id, double lat, double lon, String name, String phone) {
        return """
                {"type": "node", "id": %d, "lat": %s, "lon": %s,
                 "tags": {"name": "%s", "addr:city": "Krefeld"%s}}
                """.formatted(id, lat, lon, name, phone == null ? "" : ", \"phone\": \"" + phone + "\"");
    }

    private static String posting(String refnr, String employer, double lat, double lon) {
        return """
                {"refnr": "%s", "titel": "Staplerfahrer (m/w/d)", "arbeitgeber": "%s",
                 "aktuelleVeroeffentlichungsdatum": "2026-09-20",
                 "arbeitsort": {"plz": "47807", "ort": "Krefeld", "koordinaten": {"lat": %s, "lon": %s}}}
                """.formatted(refnr, employer, lat, lon);
    }
}
