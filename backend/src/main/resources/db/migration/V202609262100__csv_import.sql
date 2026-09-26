-- S2-10: one row per uploaded CSV (docs/08 row 4). The rows themselves become raw_document rows (source CSV) of the
-- import's source_run and run through the same pipeline as every other source.
create table csv_import (
  id uuid primary key,
  campaign_id uuid not null references campaign on delete cascade,
  source_run_id uuid references source_run on delete set null,
  file_name text not null,
  source_label text not null,              -- where the list comes from, e.g. 'LogiMAT 2026 exhibitors' (docs/08)
  mapping jsonb not null,                  -- LeadLens field -> CSV column, e.g. {"name": "Firma", "city": "Ort"}
  delimiter text not null,
  encoding text not null,
  rows_total int not null,
  rows_stored int not null,
  rows_unchanged int not null,             -- identical to a row imported before: not processed again
  rows_skipped int not null,               -- no company name
  errors jsonb not null default '[]',      -- the first problems, for the operator
  created_by text,
  created_at timestamptz not null default now()
);
create index ix_csv_import_campaign on csv_import (campaign_id, created_at desc);
