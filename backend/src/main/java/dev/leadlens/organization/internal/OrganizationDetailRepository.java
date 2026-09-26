package dev.leadlens.organization.internal;

import dev.leadlens.campaign.SourceType;
import dev.leadlens.shared.Uuids;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The rows around an organization that carry geography or are append-only: locations, contact points, aliases and
 * provenance. Written with SQL for the same reason as the campaign region: PostGIS builds the point.
 */
@Repository
class OrganizationDetailRepository {

    private final JdbcClient jdbc;

    OrganizationDetailRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Serialises entity resolution for one identity until the current transaction ends. Documents are processed by
     * asynchronous listeners, so two postings of the same employer can arrive at the same moment; without this both
     * would find no match and both would create the company. ≈ a named lock scoped to a TransactionScope.
     *
     * <p>Callers take the name lock before the domain lock, always in that order, so two sightings can never wait
     * for each other in a circle.
     */
    void lockIdentity(String key) {
        jdbc.sql("select pg_advisory_xact_lock(hashtextextended(:key, 0))")
                .param("key", key)
                .query()
                .singleValue();
    }

    /**
     * Upserts the sighting's location.
     *
     * <p>Matching is by OSM element first and by street plus postal code second. The second half is what keeps an
     * Impressum and an OSM node for the same address from becoming two locations: the Impressum has no OSM id, the
     * OSM node has one and the coordinates, and together they describe one place. Matching two addresses properly
     * is entity resolution and belongs to S2-05; this is the one case that is unambiguous.
     */
    void upsertLocation(
            UUID organizationId,
            @Nullable String osmId,
            @Nullable String street,
            @Nullable String postalCode,
            @Nullable String city,
            String countryCode,
            @Nullable Double latitude,
            @Nullable Double longitude,
            String geocodeSource) {
        Integer updated = jdbc.sql("""
                        update location
                           set street = coalesce(street, :street),
                               postal_code = coalesce(postal_code, :postalCode),
                               city = coalesce(city, :city),
                               country_code = :countryCode,
                               osm_id = coalesce(osm_id, :osmId),
                               geom = case when :lat::double precision is null then geom
                                           else st_point(:lon, :lat, 4326)::geography end,
                               geocode_source = case when :lat::double precision is null then geocode_source
                                                     else :geocodeSource end
                         where organization_id = :organizationId
                           and ((:osmId::text is not null and osm_id = :osmId)
                                or (osm_id is null
                                    and lower(coalesce(street, '')) = lower(coalesce(:street, ''))
                                    and coalesce(postal_code, '') = coalesce(:postalCode, '')))
                        """)
                .param("organizationId", organizationId)
                .param("osmId", osmId)
                .param("street", street)
                .param("postalCode", postalCode)
                .param("city", city)
                .param("countryCode", countryCode)
                .param("lat", latitude)
                .param("lon", longitude)
                .param("geocodeSource", geocodeSource)
                .update();
        if (updated > 0) {
            return;
        }

        jdbc.sql("""
                        insert into location (id, organization_id, kind, street, postal_code, city, country_code,
                                              geom, geocode_source, osm_id)
                        values (:id, :organizationId, 'UNKNOWN', :street, :postalCode, :city, :countryCode,
                                case when :lat::double precision is null then null
                                     else st_point(:lon, :lat, 4326)::geography end,
                                case when :lat::double precision is null then null else :geocodeSource end,
                                :osmId)
                        """)
                .param("id", Uuids.v7())
                .param("organizationId", organizationId)
                .param("street", street)
                .param("postalCode", postalCode)
                .param("city", city)
                .param("countryCode", countryCode)
                .param("lat", latitude)
                .param("lon", longitude)
                .param("osmId", osmId)
                .param("geocodeSource", geocodeSource)
                .update();
    }

    /** @param generic true for a switchboard or info@ address, which docs/12 treats as company, not personal, data */
    void addContactPoint(UUID organizationId, String type, String value, boolean generic) {
        jdbc.sql("""
                        insert into contact_point (id, organization_id, type, value, is_generic)
                        values (:id, :organizationId, :type, :value, :generic)
                        on conflict (organization_id, type, value) do nothing
                        """)
                .param("id", Uuids.v7())
                .param("organizationId", organizationId)
                .param("type", type)
                .param("value", value)
                .param("generic", generic)
                .update();
    }

    void addAlias(UUID organizationId, String alias, String source) {
        jdbc.sql("""
                        insert into organization_alias (organization_id, alias, source)
                        values (:organizationId, :alias, :source)
                        on conflict (organization_id, alias) do nothing
                        """)
                .param("organizationId", organizationId)
                .param("alias", alias)
                .param("source", source)
                .update();
    }

    /**
     * One row per field, so "where did you get my data?" always has an answer (docs/12).
     *
     * @param method RULE, LLM, MANUAL or SOURCE_FIELD (docs/07)
     * @param evidence the line of source text the value stands on, shown in the UI (docs/11)
     */
    void recordProvenance(
            UUID organizationId,
            String field,
            @Nullable UUID rawDocumentId,
            String method,
            double confidence,
            @Nullable String evidence) {
        jdbc.sql("""
                        insert into field_provenance (id, entity_type, entity_id, field, raw_document_id,
                                                      method, confidence, evidence, observed_at)
                        values (:id, 'organization', :entityId, :field, :rawDocumentId,
                                :method, :confidence, :evidence, now())
                        """)
                .param("id", Uuids.v7())
                .param("entityId", organizationId)
                .param("field", field)
                .param("rawDocumentId", rawDocumentId)
                .param("method", method)
                .param("confidence", confidence)
                .param("evidence", evidence)
                .update();
    }

    /**
     * The source that last proved a field, so {@link SourcePriority} can decide whether a new sighting may overwrite
     * it. Read from the provenance trail rather than from a column on {@code organization}: the trail already knows,
     * and a second place to keep it would only be a second place to get it wrong.
     */
    Optional<SourceType> sourceOf(UUID organizationId, String field) {
        return jdbc.sql("""
                        select d.source
                          from field_provenance p
                          join raw_document d on d.id = p.raw_document_id
                         where p.entity_type = 'organization' and p.entity_id = :organizationId
                           and p.field = :field
                         order by p.observed_at desc
                         limit 1
                        """)
                .param("organizationId", organizationId)
                .param("field", field)
                .query(String.class)
                .optional()
                .map(SourceType::valueOf);
    }

    /**
     * The people an Impressum names. docs/12 allows the name, the business role and when we last saw them; the
     * unique index means a re-crawl confirms a person instead of duplicating them.
     */
    void upsertPerson(UUID organizationId, String fullName, String role) {
        jdbc.sql("""
                        insert into person (id, organization_id, full_name, role, last_confirmed_at)
                        values (:id, :organizationId, :fullName, :role, now())
                        on conflict (organization_id, full_name) do update
                           set role = coalesce(excluded.role, person.role),
                               last_confirmed_at = now()
                        """)
                .param("id", Uuids.v7())
                .param("organizationId", organizationId)
                .param("fullName", fullName)
                .param("role", role)
                .update();
    }
}
