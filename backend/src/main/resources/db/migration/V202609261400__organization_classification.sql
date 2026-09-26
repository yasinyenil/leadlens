-- S2-03: one row per organization and campaign that has been classified (docs/09 §4).
-- organization_category holds the categories an organization is in; this table holds whether it was looked at at all,
-- which is what tells "not classified yet" from UNCLASSIFIED (looked at, fits nothing, goes to the review queue).
create table organization_classification (
  organization_id uuid not null references organization on delete cascade,
  campaign_id uuid not null references campaign on delete cascade,
  status text not null check (status in ('CLASSIFIED','UNCLASSIFIED','MANUAL')),
  -- sha-256 of what the model saw (company facts + the campaign's categories): classify again only when it changes
  input_hash text,
  classified_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  primary key (organization_id, campaign_id)
);
create trigger organization_classification_set_updated_at before update on organization_classification
  for each row execute function set_updated_at();
create index ix_org_classification_review on organization_classification (campaign_id) where status = 'UNCLASSIFIED';
