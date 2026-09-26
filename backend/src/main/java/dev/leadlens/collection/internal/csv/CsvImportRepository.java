package dev.leadlens.collection.internal.csv;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** {@code csv_import} (S2-10). */
@Repository
class CsvImportRepository {

    private final JdbcClient jdbc;
    private final ObjectMapper json = new ObjectMapper();

    CsvImportRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    void save(CsvImport result, UUID sourceRunId, @Nullable String user) {
        jdbc.sql("""
                        insert into csv_import (id, campaign_id, source_run_id, file_name, source_label, mapping,
                                                delimiter, encoding, rows_total, rows_stored, rows_unchanged,
                                                rows_skipped, errors, created_by, created_at)
                        values (:id, :campaignId, :sourceRunId, :fileName, :sourceLabel, cast(:mapping as jsonb),
                                :delimiter, :encoding, :total, :stored, :unchanged, :skipped, cast(:errors as jsonb),
                                :user, :createdAt)
                        """)
                .param("id", result.id())
                .param("campaignId", result.campaignId())
                .param("sourceRunId", sourceRunId)
                .param("fileName", result.fileName())
                .param("sourceLabel", result.sourceLabel())
                .param("mapping", json.writeValueAsString(result.mapping()))
                .param("delimiter", result.delimiter())
                .param("encoding", result.encoding())
                .param("total", result.rowsTotal())
                .param("stored", result.rowsStored())
                .param("unchanged", result.rowsUnchanged())
                .param("skipped", result.rowsSkipped())
                .param("errors", json.writeValueAsString(result.errors()))
                .param("user", user)
                .param("createdAt", java.sql.Timestamp.from(result.createdAt()))
                .update();
    }

    Optional<CsvImport> find(UUID id) {
        return jdbc.sql(SELECT + " where id = :id")
                .param("id", id)
                .query((rs, n) -> row(rs))
                .optional();
    }

    List<CsvImport> ofCampaign(UUID campaignId, int limit) {
        return jdbc.sql(SELECT + " where campaign_id = :campaignId order by created_at desc limit :limit")
                .param("campaignId", campaignId)
                .param("limit", limit)
                .query((rs, n) -> row(rs))
                .list();
    }

    private static final String SELECT = """
            select id, campaign_id, file_name, source_label, mapping::text as mapping, delimiter, encoding,
                   rows_total, rows_stored, rows_unchanged, rows_skipped, errors::text as errors, created_at
              from csv_import
            """;

    private CsvImport row(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new CsvImport(
                rs.getObject("id", UUID.class),
                rs.getObject("campaign_id", UUID.class),
                rs.getString("file_name"),
                rs.getString("source_label"),
                json.readValue(rs.getString("mapping"), new TypeReference<Map<String, String>>() {}),
                rs.getString("delimiter"),
                rs.getString("encoding"),
                rs.getInt("rows_total"),
                rs.getInt("rows_stored"),
                rs.getInt("rows_unchanged"),
                rs.getInt("rows_skipped"),
                json.readValue(rs.getString("errors"), new TypeReference<List<String>>() {}),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }

    /** One import as the API returns it. */
    record CsvImport(
            UUID id,
            UUID campaignId,
            String fileName,
            String sourceLabel,
            Map<String, String> mapping,
            String delimiter,
            String encoding,
            int rowsTotal,
            int rowsStored,
            int rowsUnchanged,
            int rowsSkipped,
            List<String> errors,
            Instant createdAt) {

        CsvImport {
            mapping = Map.copyOf(mapping);
            errors = List.copyOf(errors);
        }
    }
}
