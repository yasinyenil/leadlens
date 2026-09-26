package dev.leadlens.organization.internal;

import dev.leadlens.shared.subject.PersonalDataHolder;
import dev.leadlens.shared.subject.SubjectQuery;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Subject requests for the organization module (S3-05): the person rows, their personal contact points, the email
 * address wherever it is stored, and the provenance rows that name the person ({@code field = 'person:<name>'}).
 * Runs last on erasure, because the other holders find their rows through the person.
 */
@Service
@Transactional
@Order(Ordered.LOWEST_PRECEDENCE)
class PersonDataHolder implements PersonalDataHolder {

    /** The same normalisation as {@link SubjectQuery#normalisedName()}, in SQL. */
    static final String NAME = "lower(regexp_replace(btrim(%s), '\\s+', ' ', 'g'))";

    private final JdbcClient jdbc;

    PersonDataHolder(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String name() {
        return "person";
    }

    @Override
    @Transactional(readOnly = true)
    public List<Map<String, Object>> find(SubjectQuery subject) {
        List<Map<String, Object>> records = new ArrayList<>();
        for (Person person : persons(subject, false)) {
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("kind", "person");
            record.put("organizationId", person.organizationId());
            record.put("organizationName", person.organizationName());
            record.put("fullName", person.fullName());
            record.put("role", person.role());
            record.put("lastConfirmedAt", person.lastConfirmedAt());
            record.put("contacts", contactsOf(person.id()));
            record.put("sources", sourcesOf(person));
            records.add(record);
        }
        String email = subject.normalisedEmail();
        if (email != null) {
            jdbc.sql("""
                            select c.organization_id, o.name, c.value
                              from contact_point c join organization o on o.id = c.organization_id
                             where c.type = 'EMAIL' and lower(c.value) = :email and c.person_id is null
                            """)
                    .param("email", email)
                    .query((rs, n) -> {
                        Map<String, Object> record = new LinkedHashMap<>();
                        record.put("kind", "contact");
                        record.put("organizationId", rs.getObject(1, UUID.class));
                        record.put("organizationName", rs.getString(2));
                        record.put("type", "EMAIL");
                        record.put("value", rs.getString(3));
                        return record;
                    })
                    .list()
                    .forEach(records::add);
        }
        return records;
    }

    @Override
    public Erasure erase(SubjectQuery subject) {
        Set<UUID> organizations = new HashSet<>();
        int rows = 0;
        for (Person person : persons(subject, true)) {
            organizations.add(person.organizationId());
            rows += jdbc.sql("delete from field_provenance where entity_type = 'organization' and entity_id = :org and "
                            + NAME.formatted("field") + " = :field")
                    .param("org", person.organizationId())
                    .param("field", "person:" + normalise(person.fullName()))
                    .update();
            // the person's own contact points go with them (on delete cascade)
            rows += count("select count(*) from contact_point where person_id = :id", person.id());
            rows += jdbc.sql("delete from person where id = :id")
                    .param("id", person.id())
                    .update();
        }
        String email = subject.normalisedEmail();
        if (email != null) {
            organizations.addAll(jdbc.sql(
                            "select distinct organization_id from contact_point where type = 'EMAIL' and lower(value) = :email")
                    .param("email", email)
                    .query(UUID.class)
                    .list());
            rows += jdbc.sql("delete from contact_point where type = 'EMAIL' and lower(value) = :email")
                    .param("email", email)
                    .update();
        }
        return new Erasure(rows, organizations);
    }

    /**
     * By name (at the given company, or anywhere when looking and no company is given) or through the email address
     * linked to them. Erasing by name needs the company: the same name elsewhere is someone else.
     */
    private List<Person> persons(SubjectQuery subject, boolean erasing) {
        boolean byName = !erasing || subject.organizationId() != null;
        return jdbc.sql("""
                        select p.id, p.organization_id, o.name, p.full_name, p.role, p.last_confirmed_at
                          from person p join organization o on o.id = p.organization_id
                         where (:byName and %s = :name
                                and (cast(:org as uuid) is null or p.organization_id = cast(:org as uuid)))
                            or (cast(:email as text) is not null
                                and exists (select 1 from contact_point c
                                             where c.person_id = p.id and c.type = 'EMAIL'
                                               and lower(c.value) = cast(:email as text)))
                         order by o.name, p.full_name
                        """.formatted(NAME.formatted("p.full_name")))
                .param("byName", byName)
                .param("name", subject.normalisedName())
                .param("org", subject.organizationId())
                .param("email", subject.normalisedEmail())
                .query((rs, n) -> new Person(
                        rs.getObject(1, UUID.class),
                        rs.getObject(2, UUID.class),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getObject(6, OffsetDateTime.class)))
                .list();
    }

    private List<Map<String, Object>> contactsOf(UUID personId) {
        return jdbc.sql("select type, value from contact_point where person_id = :id order by type, value")
                .param("id", personId)
                .query((rs, n) -> Map.<String, Object>of("type", rs.getString(1), "value", rs.getString(2)))
                .list();
    }

    /** Where we have the person from: the provenance of {@code person:<name>} and the document behind it. */
    private List<Map<String, Object>> sourcesOf(Person person) {
        return jdbc.sql("""
                        select coalesce(d.source, 'UNKNOWN'), d.url, p.observed_at, p.evidence
                          from field_provenance p left join raw_document d on d.id = p.raw_document_id
                         where p.entity_type = 'organization' and p.entity_id = :org and %s = :field
                         order by p.observed_at desc
                        """.formatted(NAME.formatted("p.field")))
                .param("org", person.organizationId())
                .param("field", "person:" + normalise(person.fullName()))
                .query((rs, n) -> {
                    Map<String, Object> source = new LinkedHashMap<>();
                    source.put("source", rs.getString(1));
                    source.put("url", rs.getString(2));
                    source.put("observedAt", rs.getObject(3, OffsetDateTime.class));
                    source.put("evidence", rs.getString(4));
                    return source;
                })
                .list();
    }

    private int count(String sql, UUID id) {
        Integer n = jdbc.sql(sql).param("id", id).query(Integer.class).single();
        return n == null ? 0 : n;
    }

    private static String normalise(String name) {
        return new SubjectQuery(name, null, null).normalisedName();
    }

    private record Person(
            UUID id,
            UUID organizationId,
            String organizationName,
            String fullName,
            String role,
            OffsetDateTime lastConfirmedAt) {}
}
