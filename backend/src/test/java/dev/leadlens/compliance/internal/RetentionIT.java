package dev.leadlens.compliance.internal;

import static org.assertj.core.api.Assertions.assertThat;

import dev.leadlens.TestcontainersConfiguration;
import dev.leadlens.shared.Uuids;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** S3-04: every rule of the docs/07 retention table against the real schema. */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class RetentionIT {

    private static final Instant NOW = Instant.parse("2026-09-27T01:30:00Z");

    private final RetentionService retention;
    private final JdbcTemplate jdbc;
    private UUID organizationId;

    RetentionIT(RetentionService retention, JdbcTemplate jdbc) {
        this.retention = retention;
        this.jdbc = jdbc;
    }

    @BeforeEach
    void seed() {
        organizationId = organization("Rheinlager Krefeld GmbH");
    }

    @Test
    void run_oldRawDocument_emptiesContentButKeepsHashAndMetadata() {
        UUID old = rawDocument("node/1", daysAgo(91), "LLM_DONE");
        UUID pending = rawDocument("node/2", daysAgo(200), "PENDING");
        UUID recent = rawDocument("node/3", daysAgo(10), "LLM_DONE");

        RetentionService.Result result = retention.run(NOW);

        assertThat(result.removed()).containsEntry("raw_document.content", 1);
        assertThat(jdbc.queryForMap(
                        "select content, clean_text, content_hash, url from raw_document where id = ?", old))
                .containsEntry("content", "")
                .containsEntry("clean_text", null)
                .containsEntry("content_hash", "hash-node/1")
                .containsEntry("url", "https://rheinlager.example/node/1");
        assertThat(content(pending)).isNotEmpty();
        assertThat(content(recent)).isNotEmpty();
    }

    @Test
    void run_unconfirmedPerson_isDeletedWithTheirContactPoints() {
        UUID stale = person(organizationId, "Max Muster", daysAgo(400));
        UUID confirmed = person(organizationId, "Erika Beispiel", daysAgo(30));
        jdbc.update("""
                insert into contact_point (id, organization_id, person_id, type, value, is_generic)
                values (?, ?, ?, 'EMAIL', 'max.muster@rheinlager.example', false)
                """, Uuids.v7(), organizationId, stale);

        RetentionService.Result result = retention.run(NOW);

        assertThat(result.removed()).containsEntry("person", 1);
        assertThat(count("select count(*) from person where id = ?", stale)).isZero();
        assertThat(count("select count(*) from person where id = ?", confirmed)).isOne();
        assertThat(count("select count(*) from contact_point where person_id = ?", stale))
                .isZero();
    }

    @Test
    void run_unconfirmedPersonWithRecentLeadActivity_isKept() {
        UUID person = person(organizationId, "Max Muster", daysAgo(400));
        UUID lead = lead(organizationId);
        activity(lead, "CALL", daysAgo(60));

        retention.run(NOW);

        assertThat(count("select count(*) from person where id = ?", person)).isOne();
    }

    @Test
    void run_unconfirmedPersonWithOnlyAnExport_isDeleted() {
        UUID person = person(organizationId, "Max Muster", daysAgo(400));
        UUID lead = lead(organizationId);
        activity(lead, "EXPORT", daysAgo(5));
        activity(lead, "NOTE", daysAgo(500));

        retention.run(NOW);

        assertThat(count("select count(*) from person where id = ?", person)).isZero();
    }

    @Test
    void run_oldJobPosting_isDeletedButOtherSignalsStay() {
        signal("JOB_POSTING", "old", daysAgo(560));
        signal("JOB_POSTING", "recent", daysAgo(100));
        signal("NEW_LOCATION", "location", daysAgo(900));

        RetentionService.Result result = retention.run(NOW);

        assertThat(result.removed()).containsEntry("signal.JOB_POSTING", 1);
        assertThat(jdbc.queryForList("select external_id from signal order by external_id", String.class))
                .containsExactly("location", "recent");
    }

    @Test
    void run_oldLlmCalls_areDeletedAndTheRunIsAudited() {
        llmCall(daysAgo(181));
        llmCall(daysAgo(179));

        RetentionService.Result result = retention.run(NOW);

        assertThat(result.removed()).containsEntry("llm_call", 1);
        assertThat(result.failed()).isEmpty();
        assertThat(count("select count(*) from llm_call")).isOne();
        assertThat(jdbc.queryForObject(
                        "select details ->> 'removed' from audit_event where action = 'RETENTION_RUN'", String.class))
                .contains("\"llm_call\": 1")
                .contains("\"person\": 0");
    }

    private static Instant daysAgo(int days) {
        return NOW.minus(Duration.ofDays(days));
    }

    private UUID organization(String name) {
        UUID id = Uuids.v7();
        jdbc.update("insert into organization (id, name, name_normalized) values (?, ?, lower(?))", id, name, name);
        return id;
    }

    private UUID rawDocument(String externalId, Instant fetchedAt, String status) {
        UUID id = Uuids.v7();
        jdbc.update(
                """
                insert into raw_document (id, source, external_id, url, content_type, content, clean_text, content_hash,
                                          fetched_at, processing_status)
                values (?, 'OSM', ?, ?, 'application/json', '{"name": "Rheinlager"}', 'Rheinlager', ?, ?, ?)
                """,
                id,
                externalId,
                "https://rheinlager.example/" + externalId,
                "hash-" + externalId,
                Timestamp.from(fetchedAt),
                status);
        return id;
    }

    private String content(UUID id) {
        return jdbc.queryForObject("select content from raw_document where id = ?", String.class, id);
    }

    private UUID person(UUID organization, String name, Instant confirmedAt) {
        UUID id = Uuids.v7();
        jdbc.update("""
                insert into person (id, organization_id, full_name, role, last_confirmed_at)
                values (?, ?, ?, 'Geschäftsführer', ?)
                """, id, organization, name, Timestamp.from(confirmedAt));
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

    private void activity(UUID lead, String type, Instant at) {
        jdbc.update(
                "insert into lead_activity (id, lead_id, type, body, created_at) values (?, ?, ?, 'x', ?)",
                Uuids.v7(),
                lead,
                type,
                Timestamp.from(at));
    }

    private void signal(String type, String externalId, Instant occurredAt) {
        jdbc.update("""
                insert into signal (id, organization_id, type, title, occurred_at, external_id)
                values (?, ?, ?, 'Lagerist (m/w/d)', ?, ?)
                """, Uuids.v7(), organizationId, type, Timestamp.from(occurredAt), externalId);
    }

    private void llmCall(Instant at) {
        jdbc.update("""
                insert into llm_call (id, purpose, model, prompt_version, latency_ms, success, created_at)
                values (?, 'EXTRACTION', 'fake', 'v1', 10, true, ?)
                """, Uuids.v7(), Timestamp.from(at));
    }

    private int count(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
