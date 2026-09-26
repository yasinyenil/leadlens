package dev.leadlens.collection.internal;

import dev.leadlens.shared.subject.PersonalDataHolder;
import dev.leadlens.shared.subject.SubjectQuery;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Subject requests for raw documents (S3-05): the pages the person was read from (the provenance of
 * {@code person:<name>}) and any page containing their email address. The export names the page and when it was
 * fetched; erasure empties the stored copy and keeps the hash, as the retention job does after 90 days.
 */
@Service
@Transactional
@Order(10)
class RawDocumentDataHolder implements PersonalDataHolder {

    /** The same normalisation as SubjectQuery.normalisedName(), in SQL. */
    private static final String NAME = "lower(regexp_replace(btrim(%s), '\\s+', ' ', 'g'))";

    private final JdbcClient jdbc;

    RawDocumentDataHolder(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String name() {
        return "rawDocument";
    }

    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> find(SubjectQuery subject) {
        return jdbc.sql("select id, source, url, fetched_at, content = '' from raw_document where id in (" + documents()
                        + ") order by fetched_at")
                .param("byName", true)
                .param("field", "person:" + subject.normalisedName())
                .param("org", subject.organizationId())
                .param("email", subject.normalisedEmail())
                .query((rs, n) -> {
                    Map<String, Object> record = new LinkedHashMap<>();
                    record.put("source", rs.getString(2));
                    record.put("url", rs.getString(3));
                    record.put("fetchedAt", rs.getObject(4, OffsetDateTime.class));
                    record.put("contentDeleted", rs.getBoolean(5));
                    return record;
                })
                .list();
    }

    @Override
    public Erasure erase(SubjectQuery subject) {
        int rows = jdbc.sql("update raw_document set content = '', clean_text = null where id in (" + documents()
                        + ") and (content <> '' or clean_text is not null)")
                .param("byName", subject.organizationId() != null)
                .param("field", "person:" + subject.normalisedName())
                .param("org", subject.organizationId())
                .param("email", subject.normalisedEmail())
                .update();
        return new Erasure(rows, Set.<UUID>of());
    }

    /**
     * field_provenance belongs to the organization module, downstream of this one; reading it here keeps the modules
     * acyclic. Runs before the organization holder, which deletes those provenance rows.
     */
    private static String documents() {
        return """
                select raw_document_id from field_provenance
                 where :byName and raw_document_id is not null and entity_type = 'organization'
                   and %s = :field
                   and (cast(:org as uuid) is null or entity_id = cast(:org as uuid))
                union
                select id from raw_document
                 where cast(:email as text) is not null and position(cast(:email as text) in lower(content)) > 0
                """.formatted(NAME.formatted("field"));
    }
}
