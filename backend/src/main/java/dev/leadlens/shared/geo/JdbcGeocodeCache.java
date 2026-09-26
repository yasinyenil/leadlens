package dev.leadlens.shared.geo;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcGeocodeCache implements GeocodeCache {

    private final JdbcClient jdbc;

    JdbcGeocodeCache(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Entry> find(String query) {
        return jdbc.sql("select found, latitude, longitude, place_name from geocode_cache where query = :query")
                .param("query", query)
                .query((rs, rowNum) -> new Entry(
                        rs.getBoolean("found")
                                ? new Geocoder.Point(rs.getDouble("latitude"), rs.getDouble("longitude"))
                                : null,
                        rs.getString("place_name")))
                .optional();
    }

    @Override
    public void store(String query, Entry entry) {
        jdbc.sql("""
                        insert into geocode_cache (query, found, latitude, longitude, place_name)
                        values (:query, :found, :latitude, :longitude, :placeName)
                        on conflict (query) do update
                           set found = excluded.found, latitude = excluded.latitude,
                               longitude = excluded.longitude, place_name = excluded.place_name,
                               fetched_at = now()
                        """)
                .param("query", query)
                .param("found", entry.found())
                .param("latitude", entry.found() ? entry.point().latitude() : null)
                .param("longitude", entry.found() ? entry.point().longitude() : null)
                .param("placeName", entry.placeName())
                .update();
    }
}
