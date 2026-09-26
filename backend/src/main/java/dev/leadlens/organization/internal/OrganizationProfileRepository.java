package dev.leadlens.organization.internal;

import dev.leadlens.organization.internal.OrganizationDtos.ContactView;
import dev.leadlens.organization.internal.OrganizationDtos.LocationView;
import dev.leadlens.organization.internal.OrganizationDtos.OrganizationProfile;
import dev.leadlens.organization.internal.OrganizationDtos.PersonView;
import dev.leadlens.organization.internal.OrganizationDtos.ProvenanceView;
import dev.leadlens.organization.internal.OrganizationDtos.SignalView;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads one organization with everything attached to it (docs/10).
 *
 * <p>Small queries rather than one join: joining locations, contacts, people, signals and provenance in a single
 * statement multiplies the rows by every child table, and the profile page needs each list whole, not a product.
 */
@Repository
class OrganizationProfileRepository {

    private final JdbcClient jdbc;

    OrganizationProfileRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<OrganizationProfile> find(UUID id) {
        return jdbc.sql("""
                        select id, name, legal_form, register_court, register_number, vat_id, domain,
                               description, employee_range, is_staffing_agency, created_at
                          from organization
                         where id = :id and merged_into is null
                        """)
                .param("id", id)
                .query((rs, rowNum) -> new OrganizationProfile(
                        rs.getObject("id", UUID.class),
                        rs.getString("name"),
                        rs.getString("legal_form"),
                        rs.getString("register_court"),
                        rs.getString("register_number"),
                        rs.getString("vat_id"),
                        rs.getString("domain"),
                        rs.getString("description"),
                        rs.getString("employee_range"),
                        rs.getBoolean("is_staffing_agency"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        locations(id),
                        contacts(id),
                        people(id),
                        aliases(id),
                        signals(id),
                        provenance(id)))
                .optional();
    }

    /** Newest first. A busy employer can have hundreds of postings; the profile shows the recent ones. */
    private List<SignalView> signals(UUID id) {
        return jdbc.sql("""
                        select type, title, url, occurred_at
                          from signal
                         where organization_id = :id
                         order by occurred_at desc
                         limit 50
                        """)
                .param("id", id)
                .query((rs, rowNum) -> new SignalView(
                        rs.getString("type"),
                        rs.getString("title"),
                        rs.getString("url"),
                        rs.getObject("occurred_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    private List<LocationView> locations(UUID id) {
        return jdbc.sql("""
                        select id, kind, street, postal_code, city, country_code,
                               st_y(geom::geometry) as latitude, st_x(geom::geometry) as longitude
                          from location
                         where organization_id = :id
                         order by created_at
                        """)
                .param("id", id)
                .query((rs, rowNum) -> new LocationView(
                        rs.getObject("id", UUID.class),
                        rs.getString("kind"),
                        rs.getString("street"),
                        rs.getString("postal_code"),
                        rs.getString("city"),
                        rs.getString("country_code"),
                        (Double) rs.getObject("latitude"),
                        (Double) rs.getObject("longitude")))
                .list();
    }

    private List<ContactView> contacts(UUID id) {
        return jdbc.sql("""
                        select type, value, is_generic
                          from contact_point
                         where organization_id = :id
                         order by type, value
                        """)
                .param("id", id)
                .query((rs, rowNum) ->
                        new ContactView(rs.getString("type"), rs.getString("value"), rs.getBoolean("is_generic")))
                .list();
    }

    private List<PersonView> people(UUID id) {
        return jdbc.sql("""
                        select full_name, role, last_confirmed_at
                          from person
                         where organization_id = :id
                         order by full_name
                        """)
                .param("id", id)
                .query((rs, rowNum) -> new PersonView(
                        rs.getString("full_name"),
                        rs.getString("role"),
                        rs.getObject("last_confirmed_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    private List<String> aliases(UUID id) {
        return jdbc.sql("select alias from organization_alias where organization_id = :id order by alias")
                .param("id", id)
                .query(String.class)
                .list();
    }

    /** Newest first, one row per sighting of a field, so the UI can show the latest and the history behind it. */
    private List<ProvenanceView> provenance(UUID id) {
        return jdbc.sql("""
                        select p.field, p.method, p.confidence, p.observed_at, p.evidence,
                               coalesce(d.source, 'UNKNOWN') as source, d.url
                          from field_provenance p
                          left join raw_document d on d.id = p.raw_document_id
                         where p.entity_type = 'organization' and p.entity_id = :id
                         order by p.observed_at desc, p.field
                        """)
                .param("id", id)
                .query((rs, rowNum) -> new ProvenanceView(
                        rs.getString("field"),
                        rs.getString("source"),
                        rs.getString("method"),
                        (Float) rs.getObject("confidence"),
                        rs.getObject("observed_at", OffsetDateTime.class).toInstant(),
                        rs.getString("evidence"),
                        rs.getString("url")))
                .list();
    }
}
