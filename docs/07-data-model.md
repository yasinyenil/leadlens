# 07 — Data Model

Schema `leadlens`. IDs are `uuid` (UUIDv7 generated in Java by `dev.leadlens.shared.Uuids`, which keeps them
time-ordered and index-friendly).
Timestamps are `timestamptz`. Every table has `created_at`; tables whose rows change also have `updated_at`, which is
maintained by the `set_updated_at()` trigger (append-only tables — `organization_alias`, `field_provenance`,
`lead_activity`, `suppression_entry`, `llm_call`, `audit_event` — only have `created_at`).
Extensions: `postgis`, `vector`, `pg_trgm`, `unaccent` (created in schema `public` by
`infra/postgres/init/01-extensions.sql`; the application runs with `search_path = leadlens, public`).

The reference DDL below is implemented by `V202609232055__baseline_schema.sql` (S0-06). That migration additionally
contains: the timestamp columns and triggers described above, indexes on the foreign keys the pipeline joins on, and
`organization.search_vector` — a `tsvector` column (German dictionary, GIN index `ix_org_search`) generated from
`name` and `description`, which backs the full-text `q` filter of doc 10.

## ER overview
```mermaid
erDiagram
  campaign ||--o{ campaign_keyword : has
  campaign ||--o{ taxonomy_category : defines
  campaign ||--o{ campaign_type_assignment : "sorted by"
  campaign_type ||--o{ campaign_type_assignment : "given to"
  campaign ||--o{ campaign_run : triggers
  campaign_run ||--o{ source_run : groups
  source_run ||--o{ raw_document : fetched
  raw_document ||--o{ field_provenance : "evidence for"
  organization ||--o{ location : has
  organization ||--o{ person : employs
  organization ||--o{ contact_point : has
  organization ||--o{ signal : shows
  organization ||--o{ organization_alias : "known as"
  organization ||--o{ organization_category : classified
  taxonomy_category ||--o{ organization_category : ""
  campaign ||--o{ lead : produces
  organization ||--o{ lead : "is"
  lead ||--o{ lead_activity : has
```

## Tables (reference DDL — implemented as Flyway migrations)
```sql
-- Campaigns -----------------------------------------------------------------
create table campaign (
  id uuid primary key,
  name text not null,
  description text,
  region_type text not null check (region_type in ('ADMIN_AREA','RADIUS','POLYGON')),
  region_code text,                       -- e.g. 'DE-NW' (ISO 3166-2) when ADMIN_AREA
  region_center geography(Point,4326),    -- when RADIUS
  region_radius_km int,
  region_polygon geography(MultiPolygon,4326), -- resolved polygon for all types (used in queries); MultiPolygon
                                          -- because Bundesländer have islands and exclaves (S1-01)
  sources text[] not null,                -- {'OSM','JOBSUCHE','WEBSITE','CSV','PLACES'}
  schedule_cron text,                     -- null = manual only; cron in Europe/Berlin, at most hourly (S2-08)
  scoring_weights jsonb not null default '{}',
  status text not null default 'ACTIVE' check (status in ('ACTIVE','PAUSED','ARCHIVED')),
  created_at timestamptz not null default now(), updated_at timestamptz not null default now()
);
create table campaign_keyword (
  id uuid primary key, campaign_id uuid not null references campaign on delete cascade,
  term text not null, language text not null default 'de',
  kind text not null check (kind in ('SEED','EXPANDED','OSM_TAG','NEGATIVE')),
  approved boolean not null default false,  -- LLM-expanded terms need user approval
  unique (campaign_id, term, kind)
);
create table taxonomy_category (
  id uuid primary key, campaign_id uuid not null references campaign on delete cascade,
  code text not null, label text not null, description text not null, -- description is fed to the LLM
  unique (campaign_id, code)
);
-- S3-24: what a campaign is sorted by in the list ("Windenergie", "Bayern"); any number per campaign. The name is
-- the identity, compared without case. A type lives for as long as a campaign has it.
create table campaign_type (
  id uuid primary key, name text not null, created_at timestamptz not null default now()
);
create unique index ux_campaign_type_name on campaign_type (lower(name));
create table campaign_type_assignment (
  campaign_id uuid not null references campaign on delete cascade,
  campaign_type_id uuid not null references campaign_type on delete cascade,
  primary key (campaign_id, campaign_type_id)
);

-- Collection ----------------------------------------------------------------
-- S1-12: one row per press of "run now" (docs/10). source_run is per source, so without this "what happened when
-- I started the run?" had nothing to point at.
create table campaign_run (
  id uuid primary key, campaign_id uuid not null references campaign on delete cascade,
  status text not null check (status in ('RUNNING','SUCCEEDED','PARTIAL','FAILED')),
  triggered_by text not null,               -- the operator, or 'SCHEDULE' from S2-08 on
  started_at timestamptz not null, finished_at timestamptz,
  outcomes jsonb not null default '[]',     -- [{source, status, fetched, stored, error}]
  error text
);
-- One run at a time per campaign: Overpass allows a handful of queries a day (docs/08).
create unique index ux_campaign_run_active on campaign_run (campaign_id) where status = 'RUNNING';

create table source_run (
  id uuid primary key, campaign_id uuid references campaign on delete set null,
  campaign_run_id uuid references campaign_run on delete set null,
  source text not null, status text not null check (status in ('RUNNING','SUCCEEDED','FAILED','PARTIAL')),
  started_at timestamptz not null, finished_at timestamptz,
  stats jsonb not null default '{}',      -- {fetched, new, unchanged, errors}
  error text
);
create table csv_import (                -- S2-10: one row per uploaded list; its rows are raw_document rows (source CSV)
  id uuid primary key, campaign_id uuid not null references campaign on delete cascade,
  source_run_id uuid references source_run on delete set null,
  file_name text not null, source_label text not null,   -- where the list comes from (docs/08 row 4)
  mapping jsonb not null,                   -- LeadLens field -> CSV column
  delimiter text not null, encoding text not null,
  rows_total int not null, rows_stored int not null, rows_unchanged int not null, rows_skipped int not null,
  errors jsonb not null default '[]', created_by text, created_at timestamptz not null default now()
);
create table raw_document (
  id uuid primary key, source_run_id uuid references source_run on delete set null,
  source text not null, external_id text,  -- osm 'node/123', jobsuche refnr, url
  url text, content_type text not null,     -- 'application/json' | 'text/html' | 'text/csv'
  content text not null,                    -- raw payload (pruned after 90 days)
  clean_text text,                          -- extracted main text for LLM
  content_hash text not null,               -- sha256, skip unchanged
  fetched_at timestamptz not null,
  processing_status text not null default 'PENDING'
    check (processing_status in ('PENDING','RULES_DONE','LLM_DONE','SKIPPED','FAILED')),
  unique (source, external_id, content_hash)
);
-- S1-06: the website crawler's per-domain ledger. raw_document cannot answer "when did we last visit this
-- company?", because an unchanged page is deduplicated by hash and stores no row at all.
create table crawled_domain (
  domain text primary key,                  -- registrable domain, lowercased (eTLD+1)
  seed_url text not null,
  last_crawled_at timestamptz,              -- null while the first crawl is still queued
  last_status text not null check (last_status in ('PENDING','SUCCEEDED','FAILED')),
  pages_stored int not null default 0,
  error text
);

-- Organizations -------------------------------------------------------------
create table organization (
  id uuid primary key,
  name text not null, name_normalized text not null,   -- lowercased, legal form stripped, unaccented
  legal_form text,                                      -- GmbH, GmbH & Co. KG, AG, UG, e.K., ...
  register_court text, register_number text,            -- e.g. 'Amtsgericht Krefeld', 'HRB 12345'
  vat_id text,                                          -- DE123456789
  domain text,                                          -- registrable domain, lowercased
  wz_code text,                                         -- WZ 2008 division, e.g. '52' (Lagerei)
  employee_range text check (employee_range in ('1-9','10-49','50-249','250-999','1000+')),
  is_staffing_agency boolean not null default false, -- S2-02; proof in field_provenance(field='is_staffing_agency')
  description text,                                     -- LLM summary, max 300 chars
  embedding vector(768),                                -- nomic-embed-text of name+description+categories
  embedding_stale boolean not null default true,        -- S2-04: something the text is made of changed
  embedding_hash text,                                  -- sha-256 of the embedded text; unchanged → no model call
  merged_into uuid references organization,             -- set when merged (soft merge, keeps history)
  created_at timestamptz not null default now(), updated_at timestamptz not null default now()
);
create unique index ux_org_register on organization (register_court, register_number) where register_number is not null and merged_into is null;
create unique index ux_org_domain on organization (domain) where domain is not null and merged_into is null;
create index ix_org_name_trgm on organization using gin (name_normalized gin_trgm_ops);
create index ix_org_embedding on organization using hnsw (embedding vector_cosine_ops);

create table organization_alias (organization_id uuid references organization on delete cascade, alias text not null, source text not null, primary key (organization_id, alias));
create table organization_category (
  organization_id uuid references organization on delete cascade,
  category_id uuid references taxonomy_category on delete cascade,
  confidence real not null check (confidence between 0 and 1),
  primary key (organization_id, category_id)
);
create table organization_classification (             -- S2-03: was it looked at, and with what outcome
  organization_id uuid references organization on delete cascade,
  campaign_id uuid references campaign on delete cascade,
  status text not null check (status in ('CLASSIFIED','UNCLASSIFIED','MANUAL')),
  input_hash text,                                      -- sha-256 of what the model saw; classify again on change
  classified_at timestamptz not null default now(),
  primary key (organization_id, campaign_id)
);
create table merge_candidate (                          -- S2-05: rule 5 of docs/09 §5 asks a person instead of merging
  id uuid primary key,
  organization_a uuid not null references organization on delete cascade,
  organization_b uuid not null references organization on delete cascade,
  rule text not null check (rule in ('NAME_CITY','EMBEDDING')),
  reason text not null,                                 -- what the reviewer sees, e.g. "Similar name (82 %) in Krefeld"
  similarity real,
  status text not null default 'PENDING' check (status in ('PENDING','MERGED','REJECTED')),
  decided_at timestamptz,
  check (organization_a < organization_b),              -- one row per pair, whichever side found the other
  unique (organization_a, organization_b)               -- whatever the status, so "keep apart" sticks
);
create table location (
  id uuid primary key, organization_id uuid not null references organization on delete cascade,
  kind text not null check (kind in ('HQ','BRANCH','WAREHOUSE','UNKNOWN')),
  street text, postal_code text, city text, country_code char(2) not null default 'DE',
  geom geography(Point,4326), geocode_source text,      -- 'OSM','JOBSUCHE' (workplace of a posting),'NOMINATIM'
  osm_id text,
  geocode_attempted_at timestamptz                      -- S2-09: last Nominatim try; a miss is retried after 90 days
);
create index ix_location_geom on location using gist (geom);
create table geocode_cache (                            -- S2-09: every Nominatim answer, a miss included (OSMF policy)
  query text primary key,                               -- 'search|street|postal|city|cc' or 'reverse|lat|lon' (3 dp)
  found boolean not null, latitude double precision, longitude double precision,
  place_name text, fetched_at timestamptz not null default now()
);

create table person (             -- business role data only (see 12-compliance)
  id uuid primary key, organization_id uuid not null references organization on delete cascade,
  full_name text not null, role text,                   -- 'Geschäftsführer', 'Head of Logistics'
  linkedin_url text,                                    -- entered manually only
  last_confirmed_at timestamptz not null
);
create table contact_point (
  id uuid primary key, organization_id uuid not null references organization on delete cascade,
  person_id uuid references person on delete cascade,
  type text not null check (type in ('PHONE','EMAIL','WEBSITE','FAX','FORM_URL')),
  value text not null,                                  -- phone in E.164
  is_generic boolean not null default true,             -- info@, zentrale: true
  unique (organization_id, type, value)
);
create table signal (
  id uuid primary key, organization_id uuid not null references organization on delete cascade,
  type text not null check (type in ('JOB_POSTING','NEW_LOCATION','WEBSITE_CHANGE','MANUAL')),
  title text not null, url text, occurred_at timestamptz not null, payload jsonb not null default '{}',
  external_id text, unique (type, external_id)
);
create table field_provenance (   -- which document proved which field
  id uuid primary key, entity_type text not null, entity_id uuid not null, field text not null,
  raw_document_id uuid references raw_document on delete set null, method text not null check (method in ('RULE','LLM','MANUAL','SOURCE_FIELD')),
  evidence text,                            -- the line of source text the value stands on (docs/11 shows it)
  confidence real, observed_at timestamptz not null
);
create index ix_prov_entity on field_provenance (entity_type, entity_id);

-- Leads ---------------------------------------------------------------------
create table lead (
  id uuid primary key, campaign_id uuid not null references campaign on delete cascade,
  organization_id uuid not null references organization on delete cascade,
  score int not null check (score between 0 and 100),
  score_breakdown jsonb not null,           -- S2-06: [{code, label, points, max, reason}, …]; [] or {} = not scored yet
  status text not null default 'NEW' check (status in ('NEW','QUALIFIED','CONTACTED','WON','LOST','DISQUALIFIED')),
  first_seen_at timestamptz not null,
  last_scored_at timestamptz not null,      -- '-infinity' until scored; an older score never overwrites a newer one
  unique (campaign_id, organization_id)
);
create table lead_activity (
  id uuid primary key, lead_id uuid not null references lead on delete cascade,
  type text not null check (type in ('NOTE','STATUS_CHANGE','CALL','MEETING','EXPORT')), body text,
  created_by text,                          -- S3-01: who wrote it or changed the status
  created_at timestamptz not null default now()
);

-- Compliance & ops ------------------------------------------------------------
create table suppression_entry (   -- never collect / show / export these
  id uuid primary key, kind text not null check (kind in ('DOMAIN','EMAIL','PHONE','ORG_REGISTER','PERSON_NAME_ORG')),
  value_hash text not null unique, reason text not null, created_at timestamptz not null default now(),
  hint text not null default '',             -- S3-03: masked, e.g. 'in…@rheinlager.de', so the list is readable
  created_by text                           -- S3-03: who added it
);
create table llm_call (
  id uuid primary key, purpose text not null, model text not null, prompt_version text not null,
  input_tokens int, output_tokens int, latency_ms int not null, success boolean not null,
  validation_errors jsonb, raw_document_id uuid, created_at timestamptz not null default now()
);
create table audit_event (id uuid primary key, actor text not null, action text not null, target text, details jsonb, created_at timestamptz not null default now());
```
JobRunr and the Spring Modulith event publication registry create their own tables (let their auto-init run; both use the same DB).

## Retention (implemented by `compliance.RetentionJob`, daily at 03:30, S3-04)
Each module implements the rules for its own tables as a `shared.retention.RetentionTask`; the job runs them all, each
in its own transaction, and writes one `RETENTION_RUN` audit event with the rows per rule (counts only). The periods
are `leadlens.retention.*`.

| Data | Rule | Task |
|---|---|---|
| `raw_document.content`, `clean_text` | Emptied after 90 days (hash, URL, fetch time and status stay; documents still `PENDING` are kept) | `collection` `RawContentRetention` |
| `person` | Deleted, with their contact points, if `last_confirmed_at` is older than 12 months and no lead of their organization had an activity in 12 months (`EXPORT` does not count) | `organization` `PersonRetention` |
| `signal` | `JOB_POSTING` signals deleted 18 months (548 days) after `occurred_at` | `organization` `JobPostingRetention` |
| `llm_call` | Deleted after 180 days | `extraction` `LlmCallRetention` |
| Suppressed values | Blocked on insert and export since S3-03; rows already stored are deleted by the subject request (`POST /compliance/subject-requests`, S3-05), which also adds the suppression entries | — |
