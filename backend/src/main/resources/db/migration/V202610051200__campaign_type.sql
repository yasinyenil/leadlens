-- S3-24: campaign types. A campaign carries any number of them, so a long campaign list can be narrowed to
-- "Windenergie" or "Bayern". The name is the identity, compared without case: "Solar" and "solar" are one type.
create table campaign_type (
  id uuid primary key,
  name text not null,
  created_at timestamptz not null default now()
);
create unique index ux_campaign_type_name on campaign_type (lower(name));

create table campaign_type_assignment (
  campaign_id uuid not null references campaign on delete cascade,
  campaign_type_id uuid not null references campaign_type on delete cascade,
  primary key (campaign_id, campaign_type_id)
);
create index ix_campaign_type_assignment_type on campaign_type_assignment (campaign_type_id);
