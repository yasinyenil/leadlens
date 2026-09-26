package dev.leadlens.organization.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocumentStored;
import dev.leadlens.shared.Uuids;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The duplicate-rate test of S2-05: 16 sightings of 10 known companies (fixtures/entity-resolution/sightings.json) run
 * through the real pipeline, and the result is compared with the ground truth.
 *
 * <p>Three things are measured. No two companies may ever end up in one organization: a false merge silently loses a
 * company, which is worse than any duplicate. The automatic duplicate rate is reported and bounded. And the review
 * queue must offer exactly the pairs a person has to decide, so that after the review there is one organization per
 * company.
 */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DuplicateRateIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactions;
    private final JdbcTemplate jdbc;
    private final MergeCandidates candidates;
    private final MergeService merges;
    private UUID campaignId;

    DuplicateRateIT(
            ApplicationEventPublisher events,
            TransactionTemplate transactions,
            JdbcTemplate jdbc,
            MergeCandidates candidates,
            MergeService merges) {
        this.events = events;
        this.transactions = transactions;
        this.jdbc = jdbc;
        this.candidates = candidates;
        this.merges = merges;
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
    void fixtureSet_neverMergesTwoCompanies_andTheReviewLeavesOneOrganizationEach() throws IOException {
        Map<UUID, String> companyByDocument = new HashMap<>();
        for (JsonNode sighting : sightings()) {
            UUID document = publish(
                    SourceType.valueOf(sighting.path("source").asString()),
                    sighting.path("externalId").asString(),
                    sighting.path("content").asString());
            companyByDocument.put(document, sighting.path("company").asString());
        }
        int companies = new HashSet<>(companyByDocument.values()).size();

        // 1. never two companies in one organization
        assertThat(falseMerges(companyByDocument))
                .as("organizations holding more than one company")
                .isEmpty();

        // 2. what the rules manage alone: A and B have a second site that only a person can confirm
        int automatic = unmerged();
        double duplicateRate = (automatic - companies) / (double) companies;
        assertThat(automatic).isEqualTo(12);
        assertThat(duplicateRate).as("automatic duplicate rate").isLessThanOrEqualTo(0.2);

        // 3. the review queue: exactly the pairs a person must decide, and nothing between unrelated companies
        List<MergeCandidates.Candidate> queue = candidates.pending(100);
        Map<UUID, String> companyOf = companyByOrganization(companyByDocument);
        List<String> pairs = queue.stream()
                .map(c -> pair(companyOf.get(c.organizationA()), companyOf.get(c.organizationB())))
                .sorted()
                .toList();
        assertThat(pairs).containsExactly("A=A", "B=B", "D=E");

        // the reviewer merges the same-company pairs and keeps D and E apart
        for (MergeCandidates.Candidate candidate : queue) {
            if (companyOf.get(candidate.organizationA()).equals(companyOf.get(candidate.organizationB()))) {
                merges.mergeCandidate(candidate.id());
            } else {
                merges.reject(candidate.id());
            }
        }

        assertThat(unmerged()).as("organizations after the review").isEqualTo(companies);
        assertThat(falseMerges(companyByDocument)).isEmpty();
    }

    // --- helpers ---------------------------------------------------------------

    /** Every organization whose documents come from more than one company, with those companies. */
    private Map<UUID, Set<String>> falseMerges(Map<UUID, String> companyByDocument) {
        Map<UUID, Set<String>> companiesByOrganization = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList("""
                select distinct coalesce(o.merged_into, o.id) as organization_id, p.raw_document_id
                  from field_provenance p join organization o on o.id = p.entity_id
                 where p.entity_type = 'organization'
                """)) {
            String company = companyByDocument.get((UUID) row.get("raw_document_id"));
            companiesByOrganization
                    .computeIfAbsent((UUID) row.get("organization_id"), id -> new HashSet<>())
                    .add(company);
        }
        companiesByOrganization.values().removeIf(set -> set.size() < 2);
        return companiesByOrganization;
    }

    private Map<UUID, String> companyByOrganization(Map<UUID, String> companyByDocument) {
        Map<UUID, String> result = new HashMap<>();
        jdbc.queryForList("""
                        select distinct p.entity_id, p.raw_document_id from field_provenance p
                         where p.entity_type = 'organization'
                        """)
                .forEach(row -> result.put(
                        (UUID) row.get("entity_id"), companyByDocument.get((UUID) row.get("raw_document_id"))));
        return result;
    }

    private static String pair(String a, String b) {
        return a.compareTo(b) <= 0 ? a + "=" + b : b + "=" + a;
    }

    private int unmerged() {
        return jdbc.queryForObject("select count(*) from organization where merged_into is null", Integer.class);
    }

    /** Publishes one sighting and waits until the pipeline has processed it, so the order is the fixture's order. */
    private UUID publish(SourceType source, String externalId, String content) {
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
                .untilAsserted(() -> assertThat(jdbc.queryForObject(
                                "select count(*) from field_provenance where raw_document_id = ?",
                                Integer.class,
                                documentId))
                        .isPositive());
        return documentId;
    }

    private static List<JsonNode> sightings() throws IOException {
        String json = new ClassPathResource("fixtures/entity-resolution/sightings.json")
                .getContentAsString(StandardCharsets.UTF_8);
        return new ObjectMapper().readTree(json).path("sightings").valueStream().toList();
    }
}
