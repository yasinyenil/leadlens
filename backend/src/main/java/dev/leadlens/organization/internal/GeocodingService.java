package dev.leadlens.organization.internal;

import dev.leadlens.shared.geo.Geocoder;
import dev.leadlens.shared.geo.GeocodingException;
import dev.leadlens.shared.geo.GeocodingProperties;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * Gives locations without coordinates a point on the map (S2-09, docs/02 "geocode"). An Impressum names an address
 * but no coordinates; OSM and Jobsuche usually bring their own, and those are never overwritten.
 *
 * <p>Not one transaction: each location is saved as soon as Nominatim answered, so a run that stops halfway keeps
 * what it did, and no transaction stays open across a network call. A location Nominatim cannot place is tried
 * again only after {@link GeocodingProperties#retryMissesAfter()}, so it cannot block the queue.
 */
@Service
class GeocodingService {

    private static final Logger log = LoggerFactory.getLogger(GeocodingService.class);

    private final JdbcClient jdbc;
    private final Geocoder geocoder;
    private final GeocodingProperties properties;

    GeocodingService(JdbcClient jdbc, Geocoder geocoder, GeocodingProperties properties) {
        this.jdbc = jdbc;
        this.geocoder = geocoder;
        this.properties = properties;
    }

    /** @return how many locations got coordinates */
    int geocodePending() {
        if (!properties.enabled()) {
            return 0;
        }
        int located = 0;
        List<Pending> pending = pending(properties.batchSize());
        for (Pending location : pending) {
            Optional<Geocoder.Point> point;
            try {
                point = geocoder.locate(new Geocoder.Address(
                        location.street(), location.postalCode(), location.city(), location.countryCode()));
            } catch (GeocodingException unavailable) {
                // Nominatim is down or refusing: stop, keep the rest for the next run rather than marking them missed
                log.warn(
                        "Geocoding paused after {} of {} locations: {}",
                        located,
                        pending.size(),
                        unavailable.getMessage());
                break;
            }
            save(location.id(), point.orElse(null));
            located += point.isPresent() ? 1 : 0;
        }
        if (!pending.isEmpty()) {
            log.info("Geocoded {} of {} locations", located, pending.size());
        }
        return located;
    }

    private List<Pending> pending(int limit) {
        return jdbc.sql("""
                        select l.id, l.street, l.postal_code, l.city, l.country_code
                          from location l
                          join organization o on o.id = l.organization_id and o.merged_into is null
                         where l.geom is null
                           and (nullif(trim(l.postal_code), '') is not null or nullif(trim(l.city), '') is not null)
                           and (l.geocode_attempted_at is null
                                or l.geocode_attempted_at < now() - cast(:retryAfter as interval))
                         order by l.geocode_attempted_at nulls first, l.created_at
                         limit :limit
                        """)
                .param("retryAfter", properties.retryMissesAfter().toSeconds() + " seconds")
                .param("limit", limit)
                .query((rs, rowNum) -> new Pending(
                        rs.getObject("id", UUID.class),
                        rs.getString("street"),
                        rs.getString("postal_code"),
                        rs.getString("city"),
                        rs.getString("country_code")))
                .list();
    }

    /** Only a location still without a point is updated: a sighting may have brought coordinates meanwhile. */
    private void save(UUID locationId, Geocoder.@Nullable Point point) {
        jdbc.sql("""
                        update location
                           set geom = case when :found then st_point(:lon, :lat, 4326)::geography else geom end,
                               geocode_source = case when :found then 'NOMINATIM' else geocode_source end,
                               geocode_attempted_at = now()
                         where id = :id and geom is null
                        """)
                .param("found", point != null)
                .param("lat", point == null ? 0 : point.latitude())
                .param("lon", point == null ? 0 : point.longitude())
                .param("id", locationId)
                .update();
    }

    private record Pending(
            UUID id,
            @Nullable String street,
            @Nullable String postalCode,
            @Nullable String city,
            String countryCode) {}
}
