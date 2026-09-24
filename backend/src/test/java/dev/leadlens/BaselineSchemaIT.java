package dev.leadlens;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.leadlens.shared.Uuids;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/**
 * S0-06: Flyway migrates an empty database and the result matches docs/07-data-model.md.
 *
 * <p>{@code @Transactional} on a test rolls the transaction back afterwards (≈ a {@code TransactionScope} that is never
 * committed), so the tests do not see each other's rows.
 */
@Tag("integration")
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@Transactional
class BaselineSchemaIT {

    private final JdbcTemplate jdbc;

    BaselineSchemaIT(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Test
    void flyway_emptyDatabase_appliedTheBaselineMigrationSuccessfully() {
        var applied = jdbc.queryForList(
                "select version from flyway_schema_history where success order by installed_rank", String.class);

        // every migration applies in order; S1-01 added the MultiPolygon region column
        assertThat(applied).startsWith("202609232055").contains("202609242123");
    }

    @Test
    void tables_afterMigration_matchTheDataModelDoc() {
        var tables = jdbc.queryForList(
                "select table_name from information_schema.tables where table_schema = 'leadlens'", String.class);

        assertThat(tables)
                .contains(
                        "campaign",
                        "campaign_keyword",
                        "taxonomy_category",
                        "source_run",
                        "raw_document",
                        "organization",
                        "organization_alias",
                        "organization_category",
                        "location",
                        "person",
                        "contact_point",
                        "signal",
                        "field_provenance",
                        "lead",
                        "lead_activity",
                        "suppression_entry",
                        "llm_call",
                        "audit_event");
    }

    @Test
    void indexes_afterMigration_coverGeoVectorTrigramAndFullText() {
        var indexes = jdbc.queryForList("select indexname from pg_indexes where schemaname = 'leadlens'", String.class);

        assertThat(indexes)
                .contains(
                        "ix_location_geom", // PostGIS gist, radius search
                        "ix_org_embedding", // pgvector hnsw, semantic search
                        "ix_org_name_trgm", // pg_trgm, fuzzy name matching
                        "ix_org_search", // full text, the `q` filter of docs/10
                        "ux_org_register",
                        "ux_org_domain");
    }

    @Test
    void lead_scoreAbove100_isRejectedByCheckConstraint() {
        UUID campaignId = insertCampaign("Warehouse NRW");
        UUID organizationId = insertOrganization("Muster Logistik GmbH", null);

        assertThatThrownBy(() -> insertLead(campaignId, organizationId, 101))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void campaign_deleted_cascadesToKeywordsAndLeads() {
        UUID campaignId = insertCampaign("Warehouse NRW");
        UUID organizationId = insertOrganization("Muster Logistik GmbH", null);
        jdbc.update(
                "insert into campaign_keyword (id, campaign_id, term, kind) values (?, ?, 'warehouse', 'SEED')",
                Uuids.v7(),
                campaignId);
        insertLead(campaignId, organizationId, 55);

        jdbc.update("delete from campaign where id = ?", campaignId);

        assertThat(count("campaign_keyword")).isZero();
        assertThat(count("lead")).isZero();
        assertThat(count("organization")).isEqualTo(1); // organizations outlive a campaign
    }

    @Test
    void updatedAt_rowChanged_isBumpedByTrigger() {
        UUID campaignId = insertCampaign("Warehouse NRW");

        jdbc.update("update campaign set name = 'Warehouse NRW (2026)' where id = ?", campaignId);

        Boolean bumped = jdbc.queryForObject(
                "select updated_at > created_at from campaign where id = ?", Boolean.class, campaignId);
        assertThat(bumped).isTrue();
    }

    @Test
    void organizationEmbedding_wrongDimension_isRejected() {
        UUID id = insertOrganization("Muster Logistik GmbH", null);

        assertThatThrownBy(
                        () -> jdbc.update("update organization set embedding = ?::vector where id = ?", "[1,2,3]", id))
                .isInstanceOfAny(DataIntegrityViolationException.class, UncategorizedSQLException.class);
    }

    @Test
    void searchVector_germanDescription_isFoundByStemmedQuery() {
        insertOrganization("Muster Logistik GmbH", "Betreiber einer Lagerhalle in Krefeld");

        Integer hits = jdbc.queryForObject(
                "select count(*) from organization where search_vector @@ plainto_tsquery('german', 'Lagerhallen')",
                Integer.class);

        assertThat(hits).isEqualTo(1);
    }

    // --- helpers ---------------------------------------------------------------

    private UUID insertCampaign(String name) {
        UUID id = Uuids.v7();
        jdbc.update(
                "insert into campaign (id, name, region_type, region_code, sources) values (?, ?, 'ADMIN_AREA', 'DE-NW', string_to_array('OSM,WEBSITE', ','))",
                id,
                name);
        return id;
    }

    private UUID insertOrganization(String name, String description) {
        UUID id = Uuids.v7();
        jdbc.update(
                "insert into organization (id, name, name_normalized, description) values (?, ?, lower(?), ?)",
                id,
                name,
                name,
                description);
        return id;
    }

    private void insertLead(UUID campaignId, UUID organizationId, int score) {
        jdbc.update(
                "insert into lead (id, campaign_id, organization_id, score, score_breakdown, first_seen_at, last_scored_at) values (?, ?, ?, ?, '{}'::jsonb, ?, ?)",
                Uuids.v7(),
                campaignId,
                organizationId,
                score,
                // the JDBC driver cannot infer a type for java.time.Instant; timestamptz maps to OffsetDateTime
                OffsetDateTime.now(),
                OffsetDateTime.now());
    }

    private Integer count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
