-- S1-01: Bundesland boundaries are genuinely multipolygons (islands and exclaves: Rügen, Helgoland,
-- Büsingen, ...), so the geography(Polygon) of doc 07 cannot hold them. The RADIUS buffer is wrapped in
-- ST_Multi for the same column.
alter table campaign
    alter column region_polygon type geography(MultiPolygon, 4326)
        using st_multi(region_polygon::geometry)::geography;

create index ix_campaign_region on campaign using gist (region_polygon);
