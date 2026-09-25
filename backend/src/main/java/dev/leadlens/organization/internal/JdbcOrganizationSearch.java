package dev.leadlens.organization.internal;

import dev.leadlens.organization.OrganizationSearch;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Implements the module read API on top of {@code organization} and {@code location}.
 *
 * <p>Merged records are never returned: after a merge the survivor carries the data, and the merged one only exists
 * so that old links keep working (docs/09 §5).
 */
@Repository
class JdbcOrganizationSearch implements OrganizationSearch {

    private final JdbcClient jdbc;

    JdbcOrganizationSearch(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<UUID> matching(Filter filter) {
        // websearch_to_tsquery understands what a person types, including quoted phrases and -exclusions, and
        // never throws on malformed input the way to_tsquery does.
        return jdbc.sql("""
                        select o.id
                          from organization o
                         where o.merged_into is null
                           and (:text::text is null or o.search_vector @@ websearch_to_tsquery('german', :text))
                           and (:city::text is null or exists (
                                   select 1 from location l
                                    where l.organization_id = o.id
                                      and lower(l.city) = :city))
                        """)
                .param("text", blankToNull(filter.text()))
                .param("city", lowerOrNull(filter.city()))
                .query(UUID.class)
                .list();
    }

    @Override
    public List<Summary> summaries(List<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                        select o.id, o.name, o.legal_form, o.domain, o.register_number,
                               l.city, l.postal_code,
                               (select c.value from contact_point c
                                 where c.organization_id = o.id and c.type = 'WEBSITE' limit 1) as website
                          from organization o
                          left join lateral (
                               select city, postal_code from location
                                where organization_id = o.id
                                order by created_at
                                limit 1) l on true
                         where o.id in (:ids)
                        """)
                .param("ids", ids)
                .query((rs, rowNum) -> new Summary(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("legal_form"),
                        rs.getString("city"),
                        rs.getString("postal_code"),
                        rs.getString("website"),
                        rs.getString("domain"),
                        rs.getString("register_number") != null))
                .list();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String lowerOrNull(String value) {
        String trimmed = blankToNull(value);
        return trimmed == null ? null : trimmed.toLowerCase(Locale.GERMAN);
    }
}
