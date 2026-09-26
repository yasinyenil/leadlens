-- S2-09: geocoding with Nominatim (docs/08 row 6). The OSMF usage policy asks for results to be cached; every answer,
-- a miss included, is kept here, so the same address or centre is never asked twice.
create table geocode_cache (
  query text primary key,                  -- 'search|<street>|<postal code>|<city>|<country>' or 'reverse|<lat>|<lon>'
  found boolean not null,
  latitude double precision,
  longitude double precision,
  place_name text,                         -- reverse lookups: the city, town or village
  fetched_at timestamptz not null default now()
);

-- A location Nominatim could not place is tried again only after a while, so it cannot block the queue.
alter table location add column geocode_attempted_at timestamptz;
create index ix_location_ungeocoded on location (created_at) where geom is null;
