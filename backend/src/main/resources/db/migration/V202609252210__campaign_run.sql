-- S1-12: a campaign run groups the source runs it triggered.
-- docs/10 promises POST /campaigns/{id}/runs and GET /runs/{runId}, and docs/07 had no table for it: source_run is
-- per source, so "what happened when I pressed run?" had no row to point at.
create table campaign_run (
  id uuid primary key,
  campaign_id uuid not null references campaign on delete cascade,
  status text not null check (status in ('RUNNING','SUCCEEDED','PARTIAL','FAILED')),
  triggered_by text not null,               -- the operator, or 'SCHEDULE' once S2-08 exists
  started_at timestamptz not null,
  finished_at timestamptz,
  outcomes jsonb not null default '[]',     -- one entry per source: [{source, status, fetched, stored, error}]
  error text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger campaign_run_set_updated_at before update on campaign_run
  for each row execute function set_updated_at();
create index ix_campaign_run_campaign on campaign_run (campaign_id, started_at desc);

-- Only one run at a time per campaign. Overpass allows a handful of queries a day (docs/08), and two runs racing
-- each other is the fastest way to spend them all.
create unique index ux_campaign_run_active on campaign_run (campaign_id) where status = 'RUNNING';

alter table source_run add column campaign_run_id uuid references campaign_run on delete set null;
create index ix_source_run_campaign_run on source_run (campaign_run_id);
