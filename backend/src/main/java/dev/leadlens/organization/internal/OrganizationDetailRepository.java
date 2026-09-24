package dev.leadlens.organization.internal;

import dev.leadlens.shared.Uuids;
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

    /** Upserts the sighting's location. A second sighting of the same OSM element updates it instead of duplicating. */
    void upsertLocation(
            UUID organizationId,
            @Nullable String osmId,
            @Nullable String street,
            @Nullable String postalCode,
            @Nullable String city,
            String countryCode,
            @Nullable Double latitude,
            @Nullable Double longitude) {
        Integer updated = jdbc.sql("""
                        update location
                           set street = :street, postal_code = :postalCode, city = :city,
                               country_code = :countryCode,
                               geom = case when :lat::double precision is null then geom
                                           else st_point(:lon, :lat, 4326)::geography end,
                               geocode_source = case when :lat::double precision is null then geocode_source
                                                     else 'OSM' end
                         where organization_id = :organizationId
                           and osm_id is not distinct from :osmId
                        """)
                .param("organizationId", organizationId)
                .param("osmId", osmId)
                .param("street", street)
                .param("postalCode", postalCode)
                .param("city", city)
                .param("countryCode", countryCode)
                .param("lat", latitude)
                .param("lon", longitude)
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
                                case when :lat::double precision is null then null else 'OSM' end,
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

    /** One row per field, so "where did you get my data?" always has an answer (docs/12). */
    void recordProvenance(UUID organizationId, String entityType, UUID entityId, String field, UUID rawDocumentId) {
        jdbc.sql("""
                        insert into field_provenance (id, entity_type, entity_id, field, raw_document_id,
                                                      method, confidence, observed_at)
                        values (:id, :entityType, :entityId, :field, :rawDocumentId, 'SOURCE_FIELD', 1.0, now())
                        """)
                .param("id", Uuids.v7())
                .param("entityType", entityType)
                .param("entityId", entityId)
                .param("field", field)
                .param("rawDocumentId", rawDocumentId)
                .update();
    }
}
