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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

/** S3-09 end to end: a stored Wikidata row becomes an organization with a lead, through the event registry. */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class WikidataToOrganizationIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private static final String ROW = """
            {"company": {"value": "http://www.wikidata.org/entity/Q100001"},
             "label": {"value": "Rheinlager Logistik"},
             "website": {"value": "https://www.rheinlager-logistik-e2e.de/"},
             "employees": {"value": "320"},
             "headquarters": {"value": "Krefeld"},
             "postalCode": {"value": "47809"},
             "location": {"value": "Point(6.5912 51.3401)"},
             "legalForm": {"value": "Aktiengesellschaft"},
             "industries": {"value": "Logistik|logistics"}}
            """;

    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final JdbcTemplate jdbc;
    private UUID campaignId;

    WikidataToOrganizationIT(ApplicationEventPublisher events, TransactionTemplate transactions, JdbcTemplate jdbc) {
        this.events = events;
        this.transactions = transactions;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void createCampaign() {
        campaignId = Uuids.v7();
        jdbc.update("""
                insert into campaign (id, name, region_type, region_code, sources)
                values (?, 'Warehouse NRW', 'ADMIN_AREA', 'DE-NW', string_to_array('WIKIDATA', ','))
                """, campaignId);
    }

    @Test
    void storedRow_becomesOrganizationWithHeadquartersSizeAndLead() {
        publish("Q100001", ROW);

        await().atMost(TIMEOUT).until(() -> count("lead") == 1);
        Map<String, Object> organization =
                jdbc.queryForMap("select name, legal_form, domain, employee_range, description from organization");
        assertThat(organization)
                .containsEntry("name", "Rheinlager Logistik")
                .containsEntry("legal_form", "AG")
                .containsEntry("domain", "rheinlager-logistik-e2e.de")
                .containsEntry("employee_range", "250-999")
                .containsEntry("description", "Industry: Logistik");
        assertThat(jdbc.queryForObject("select city from location", String.class))
                .isEqualTo("Krefeld");
        assertThat(jdbc.queryForObject("select evidence from field_provenance where field = 'name'", String.class))
                .isEqualTo("Wikidata Q100001: Rheinlager Logistik");
        assertThat(sources()).containsExactly("WIKIDATA");
    }

    @Test
    void sameCompanyFromOsm_isMergedAndKeepsWikidatasName() {
        publish("Q100001", ROW);
        await().atMost(TIMEOUT).until(() -> count("organization") == 1);

        transactions.executeWithoutResult(status -> {
            UUID documentId = Uuids.v7();
            String element = """
                    {"type": "node", "id": 42, "lat": 51.3401, "lon": 6.5912,
                     "tags": {"name": "Rheinlager", "website": "https://rheinlager-logistik-e2e.de"}}
                    """;
            jdbc.update("""
                    insert into raw_document (id, source, external_id, content_type, content, content_hash, fetched_at)
                    values (?, 'OSM', 'node/42', 'application/json', ?, md5(?), now())
                    """, documentId, element, element);
            events.publishEvent(new RawDocumentStored(documentId, campaignId, SourceType.OSM, "node/42"));
        });

        await().atMost(TIMEOUT).until(() -> sources().contains("OSM"));
        assertThat(count("organization")).isOne();
        assertThat(jdbc.queryForObject("select name from organization", String.class))
                .isEqualTo("Rheinlager Logistik");
    }

    private void publish(String itemId, String json) {
        transactions.executeWithoutResult(status -> {
            UUID documentId = Uuids.v7();
            jdbc.update("""
                    insert into raw_document (id, source, external_id, content_type, content, content_hash, fetched_at)
                    values (?, 'WIKIDATA', ?, 'application/sparql-results+json', ?, md5(?), now())
                    """, documentId, itemId, json, json);
            events.publishEvent(new RawDocumentStored(documentId, campaignId, SourceType.WIKIDATA, itemId));
        });
    }

    /** The sources behind the organization's fields, as the export's attribution reads them. */
    private java.util.List<String> sources() {
        return jdbc.queryForList("""
                select distinct d.source from field_provenance p join raw_document d on d.id = p.raw_document_id
                 order by d.source
                """, String.class);
    }

    private int count(String table) {
        Integer n = jdbc.queryForObject("select count(*) from " + table, Integer.class);
        return n == null ? 0 : n;
    }
}
