package dev.leadlens.organization.internal;

import dev.leadlens.organization.OrganizationExport;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Implements the export read API with one query per table and batch, not one per company. */
@Repository
@Transactional(readOnly = true)
class JdbcOrganizationExport implements OrganizationExport {

    /** Postgres takes more, but a bounded IN list keeps each plan cheap. */
    private static final int BATCH = 1_000;

    private final JdbcClient jdbc;

    JdbcOrganizationExport(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<UUID, Row> rows(List<UUID> organizationIds) {
        Map<UUID, Row> rows = new LinkedHashMap<>();
        for (int from = 0; from < organizationIds.size(); from += BATCH) {
            rows.putAll(batch(organizationIds.subList(from, Math.min(from + BATCH, organizationIds.size()))));
        }
        return rows;
    }

    private Map<UUID, Row> batch(List<UUID> ids) {
        Map<UUID, List<String>> phones = contacts(ids, "PHONE");
        Map<UUID, List<String>> emails = contacts(ids, "EMAIL");
        Map<UUID, List<String>> websites = contacts(ids, "WEBSITE");
        Map<UUID, List<Person>> people = people(ids);
        Map<UUID, List<String>> sources = sources(ids);
        Map<UUID, Row> rows = new HashMap<>();
        jdbc.sql("""
                        select o.id, o.name, o.legal_form, o.register_court, o.register_number, o.domain,
                               l.street, l.postal_code, l.city
                          from organization o
                          left join lateral (select street, postal_code, city from location
                                              where organization_id = o.id order by created_at limit 1) l on true
                         where o.id in (:ids)
                        """)
                .param("ids", ids)
                .query((rs, n) -> {
                    UUID id = rs.getObject("id", UUID.class);
                    List<String> site = websites.getOrDefault(id, List.of());
                    return new Row(
                            id,
                            rs.getString("name"),
                            rs.getString("legal_form"),
                            rs.getString("register_court"),
                            rs.getString("register_number"),
                            rs.getString("domain"),
                            site.isEmpty() ? null : site.getFirst(),
                            rs.getString("street"),
                            rs.getString("postal_code"),
                            rs.getString("city"),
                            phones.getOrDefault(id, List.of()),
                            emails.getOrDefault(id, List.of()),
                            people.getOrDefault(id, List.of()),
                            sources.getOrDefault(id, List.of()));
                })
                .list()
                .forEach(row -> rows.put(row.id(), row));
        return rows;
    }

    private Map<UUID, List<String>> contacts(List<UUID> ids, String type) {
        Map<UUID, List<String>> byOrganization = new HashMap<>();
        jdbc.sql("""
                        select organization_id, value from contact_point
                         where organization_id in (:ids) and type = :type
                         order by organization_id, is_generic desc, value
                        """)
                .param("ids", ids)
                .param("type", type)
                .query((rs, n) -> Map.entry(rs.getObject("organization_id", UUID.class), rs.getString("value")))
                .list()
                .forEach(e -> byOrganization
                        .computeIfAbsent(e.getKey(), k -> new ArrayList<>())
                        .add(e.getValue()));
        return byOrganization;
    }

    private Map<UUID, List<Person>> people(List<UUID> ids) {
        Map<UUID, List<Person>> byOrganization = new HashMap<>();
        jdbc.sql("""
                        select organization_id, full_name, role from person
                         where organization_id in (:ids)
                         order by organization_id, full_name
                        """)
                .param("ids", ids)
                .query((rs, n) -> Map.entry(
                        rs.getObject("organization_id", UUID.class),
                        new Person(rs.getString("full_name"), rs.getString("role"))))
                .list()
                .forEach(e -> byOrganization
                        .computeIfAbsent(e.getKey(), k -> new ArrayList<>())
                        .add(e.getValue()));
        return byOrganization;
    }

    private Map<UUID, List<String>> sources(List<UUID> ids) {
        Map<UUID, List<String>> byOrganization = new HashMap<>();
        jdbc.sql("""
                        select distinct p.entity_id, d.source
                          from field_provenance p
                          join raw_document d on d.id = p.raw_document_id
                         where p.entity_type = 'organization' and p.entity_id in (:ids)
                         order by p.entity_id, d.source
                        """)
                .param("ids", ids)
                .query((rs, n) -> Map.entry(rs.getObject("entity_id", UUID.class), rs.getString("source")))
                .list()
                .forEach(e -> byOrganization
                        .computeIfAbsent(e.getKey(), k -> new ArrayList<>())
                        .add(e.getValue()));
        return byOrganization;
    }
}
