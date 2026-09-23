-- S0-06 baseline schema, implements docs/07-data-model.md.
-- Schema `leadlens` and the extensions (postgis, vector, pg_trgm, unaccent in `public`) come from
-- infra/postgres/init/01-extensions.sql. Flyway runs with search_path = leadlens, public.
-- IDs are UUIDv7 generated in Java (dev.leadlens.shared.Uuids), so no database default.

-- updated_at is maintained by the database, so every writer (app, JobRunr, manual SQL) is covered.
-- clock_timestamp(), not now(): now() is the transaction start time, so a row inserted and updated in the
-- same transaction would keep updated_at = created_at.
create function set_updated_at() returns trigger language plpgsql as $$
begin
  new.updated_at = clock_timestamp();
  return new;
end;
$$;

-- Campaigns -------------------------------------------------------------------
create table campaign (
  id uuid primary key,
  name text not null,
  description text,
  region_type text not null check (region_type in ('ADMIN_AREA','RADIUS','POLYGON')),
  region_code text,                       -- e.g. 'DE-NW' (ISO 3166-2) when ADMIN_AREA
  region_center geography(Point,4326),    -- when RADIUS
  region_radius_km int,
  region_polygon geography(Polygon,4326), -- resolved polygon for all types (used in queries)
  sources text[] not null,                -- {'OSM','JOBSUCHE','WEBSITE','CSV','PLACES'}
  schedule_cron text,                     -- null = manual only
  scoring_weights jsonb not null default '{}',
  status text not null default 'ACTIVE' check (status in ('ACTIVE','PAUSED','ARCHIVED')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger campaign_set_updated_at before update on campaign for each row execute function set_updated_at();

create table campaign_keyword (
  id uuid primary key,
  campaign_id uuid not null references campaign on delete cascade,
  term text not null,
  language text not null default 'de',
  kind text not null check (kind in ('SEED','EXPANDED','OSM_TAG','NEGATIVE')),
  approved boolean not null default false,  -- LLM-expanded terms need user approval
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (campaign_id, term, kind)
);
create trigger campaign_keyword_set_updated_at before update on campaign_keyword
  for each row execute function set_updated_at();

create table taxonomy_category (
  id uuid primary key,
  campaign_id uuid not null references campaign on delete cascade,
  code text not null,
  label text not null,
  description text not null,                -- description is fed to the LLM
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (campaign_id, code)
);
create trigger taxonomy_category_set_updated_at before update on taxonomy_category
  for each row execute function set_updated_at();

-- Collection ------------------------------------------------------------------
create table source_run (
  id uuid primary key,
  campaign_id uuid references campaign on delete set null,
  source text not null,
  status text not null check (status in ('RUNNING','SUCCEEDED','FAILED','PARTIAL')),
  started_at timestamptz not null,
  finished_at timestamptz,
  stats jsonb not null default '{}',        -- {fetched, new, unchanged, errors}
  error text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger source_run_set_updated_at before update on source_run for each row execute function set_updated_at();
create index ix_source_run_campaign on source_run (campaign_id, started_at desc);

create table raw_document (
  id uuid primary key,
  source_run_id uuid references source_run on delete set null,
  source text not null,
  external_id text,                         -- osm 'node/123', jobsuche refnr, url
  url text,
  content_type text not null,               -- 'application/json' | 'text/html' | 'text/csv'
  content text not null,                    -- raw payload (pruned after 90 days)
  clean_text text,                          -- extracted main text for LLM
  content_hash text not null,               -- sha256, skip unchanged
  fetched_at timestamptz not null,
  processing_status text not null default 'PENDING'
    check (processing_status in ('PENDING','RULES_DONE','LLM_DONE','SKIPPED','FAILED')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  -- nulls not distinct: a document without external_id must still deduplicate by (source, hash)
  unique nulls not distinct (source, external_id, content_hash)
);
create trigger raw_document_set_updated_at before update on raw_document
  for each row execute function set_updated_at();
create index ix_raw_document_processing on raw_document (processing_status, fetched_at);
create index ix_raw_document_source_run on raw_document (source_run_id);

-- Organizations ---------------------------------------------------------------
create table organization (
  id uuid primary key,
  name text not null,
  name_normalized text not null,            -- lowercased, legal form stripped, unaccented
  legal_form text,                          -- GmbH, GmbH & Co. KG, AG, UG, e.K., ...
  register_court text,
  register_number text,                     -- e.g. 'Amtsgericht Krefeld', 'HRB 12345'
  vat_id text,                              -- DE123456789
  domain text,                              -- registrable domain, lowercased
  wz_code text,                             -- WZ 2008 division, e.g. '52' (Lagerei)
  employee_range text check (employee_range in ('1-9','10-49','50-249','250-999','1000+')),
  description text,                         -- LLM summary, max 300 chars
  embedding vector(768),                    -- nomic-embed-text of name+description+categories
  -- Full-text search for the `q` filter of docs/10. German dictionary; pg_trgm covers fuzzy name matching.
  search_vector tsvector generated always as (
    to_tsvector('german', coalesce(name, '') || ' ' || coalesce(description, ''))
  ) stored,
  merged_into uuid references organization, -- set when merged (soft merge, keeps history)
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger organization_set_updated_at before update on organization
  for each row execute function set_updated_at();
create unique index ux_org_register on organization (register_court, register_number)
  where register_number is not null and merged_into is null;
create unique index ux_org_domain on organization (domain) where domain is not null and merged_into is null;
create index ix_org_name_trgm on organization using gin (name_normalized gin_trgm_ops);
create index ix_org_embedding on organization using hnsw (embedding vector_cosine_ops);
create index ix_org_search on organization using gin (search_vector);
create index ix_org_merged_into on organization (merged_into) where merged_into is not null;

create table organization_alias (
  organization_id uuid not null references organization on delete cascade,
  alias text not null,
  source text not null,
  created_at timestamptz not null default now(),
  primary key (organization_id, alias)
);

create table organization_category (
  organization_id uuid not null references organization on delete cascade,
  category_id uuid not null references taxonomy_category on delete cascade,
  confidence real not null check (confidence between 0 and 1),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  primary key (organization_id, category_id)
);
create trigger organization_category_set_updated_at before update on organization_category
  for each row execute function set_updated_at();
create index ix_org_category_category on organization_category (category_id);

create table location (
  id uuid primary key,
  organization_id uuid not null references organization on delete cascade,
  kind text not null check (kind in ('HQ','BRANCH','WAREHOUSE','UNKNOWN')),
  street text,
  postal_code text,
  city text,
  country_code char(2) not null default 'DE',
  geom geography(Point,4326),
  geocode_source text,                      -- 'OSM','NOMINATIM'
  osm_id text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger location_set_updated_at before update on location for each row execute function set_updated_at();
create index ix_location_geom on location using gist (geom);
create index ix_location_organization on location (organization_id);

create table person (                       -- business role data only (see docs/12-compliance)
  id uuid primary key,
  organization_id uuid not null references organization on delete cascade,
  full_name text not null,
  role text,                                -- 'Geschäftsführer', 'Head of Logistics'
  linkedin_url text,                        -- entered manually only
  last_confirmed_at timestamptz not null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger person_set_updated_at before update on person for each row execute function set_updated_at();
create index ix_person_organization on person (organization_id);

create table contact_point (
  id uuid primary key,
  organization_id uuid not null references organization on delete cascade,
  person_id uuid references person on delete cascade,
  type text not null check (type in ('PHONE','EMAIL','WEBSITE','FAX','FORM_URL')),
  value text not null,                      -- phone in E.164
  is_generic boolean not null default true, -- info@, zentrale: true
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (organization_id, type, value)
);
create trigger contact_point_set_updated_at before update on contact_point
  for each row execute function set_updated_at();
create index ix_contact_point_person on contact_point (person_id);

create table signal (
  id uuid primary key,
  organization_id uuid not null references organization on delete cascade,
  type text not null check (type in ('JOB_POSTING','NEW_LOCATION','WEBSITE_CHANGE','MANUAL')),
  title text not null,
  url text,
  occurred_at timestamptz not null,
  payload jsonb not null default '{}',
  external_id text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  -- nulls distinct (the default): MANUAL signals have no external_id and must not collide
  unique (type, external_id)
);
create trigger signal_set_updated_at before update on signal for each row execute function set_updated_at();
create index ix_signal_organization on signal (organization_id, occurred_at desc);

create table field_provenance (             -- which document proved which field
  id uuid primary key,
  entity_type text not null,
  entity_id uuid not null,
  field text not null,
  raw_document_id uuid references raw_document on delete set null,
  method text not null check (method in ('RULE','LLM','MANUAL','SOURCE_FIELD')),
  confidence real,
  observed_at timestamptz not null,
  created_at timestamptz not null default now()
);
create index ix_prov_entity on field_provenance (entity_type, entity_id);

-- Leads -----------------------------------------------------------------------
create table lead (
  id uuid primary key,
  campaign_id uuid not null references campaign on delete cascade,
  organization_id uuid not null references organization on delete cascade,
  score int not null check (score between 0 and 100),
  score_breakdown jsonb not null,
  status text not null default 'NEW'
    check (status in ('NEW','QUALIFIED','CONTACTED','WON','LOST','DISQUALIFIED')),
  first_seen_at timestamptz not null,
  last_scored_at timestamptz not null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (campaign_id, organization_id)
);
create trigger lead_set_updated_at before update on lead for each row execute function set_updated_at();
create index ix_lead_campaign_score on lead (campaign_id, score desc);
create index ix_lead_organization on lead (organization_id);

create table lead_activity (
  id uuid primary key,
  lead_id uuid not null references lead on delete cascade,
  type text not null check (type in ('NOTE','STATUS_CHANGE','CALL','MEETING','EXPORT')),
  body text,
  created_at timestamptz not null default now()
);
create index ix_lead_activity_lead on lead_activity (lead_id, created_at desc);

-- Compliance & ops --------------------------------------------------------------
create table suppression_entry (            -- never collect / show / export these
  id uuid primary key,
  kind text not null check (kind in ('DOMAIN','EMAIL','PHONE','ORG_REGISTER','PERSON_NAME_ORG')),
  value_hash text not null unique,
  reason text not null,
  created_at timestamptz not null default now()
);

create table llm_call (
  id uuid primary key,
  purpose text not null,
  model text not null,
  prompt_version text not null,
  input_tokens int,
  output_tokens int,
  latency_ms int not null,
  success boolean not null,
  validation_errors jsonb,
  raw_document_id uuid,
  created_at timestamptz not null default now()
);
create index ix_llm_call_created on llm_call (created_at);

create table audit_event (
  id uuid primary key,
  actor text not null,
  action text not null,
  target text,
  details jsonb,
  created_at timestamptz not null default now()
);
create index ix_audit_event_created on audit_event (created_at);
