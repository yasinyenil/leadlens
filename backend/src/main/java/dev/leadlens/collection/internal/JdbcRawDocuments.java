package dev.leadlens.collection.internal;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.collection.RawDocuments;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Implements the module's read API on top of {@code raw_document}. */
@Repository
class JdbcRawDocuments implements RawDocuments {

    private final JdbcClient jdbc;

    JdbcRawDocuments(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<StoredDocument> find(UUID id) {
        return jdbc.sql("""
                        select id, source, external_id, url, content_type, content, clean_text
                          from raw_document
                         where id = :id
                        """)
                .param("id", id)
                .query((rs, rowNum) -> new StoredDocument(
                        rs.getObject("id", UUID.class),
                        SourceType.valueOf(rs.getString("source")),
                        rs.getString("external_id"),
                        rs.getString("url"),
                        rs.getString("content_type"),
                        rs.getString("content"),
                        rs.getString("clean_text")))
                .optional();
    }
}
