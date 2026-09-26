-- S2-05: rule 5 of docs/09 §5 does not merge, it asks. One row per pair of organizations that might be the same
-- company, until a person merges them or keeps them apart. A decided pair is never proposed again: the pair is
-- unique whatever its status, so "keep apart" sticks.
create table merge_candidate (
  id uuid primary key,
  organization_a uuid not null references organization on delete cascade,
  organization_b uuid not null references organization on delete cascade,
  rule text not null check (rule in ('NAME_CITY','EMBEDDING')),
  reason text not null,                     -- what the operator sees: why these two look alike
  similarity real,
  status text not null default 'PENDING' check (status in ('PENDING','MERGED','REJECTED')),
  decided_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  check (organization_a < organization_b),  -- one row per pair, whichever side found the other
  unique (organization_a, organization_b)
);
create trigger merge_candidate_set_updated_at before update on merge_candidate
  for each row execute function set_updated_at();
create index ix_merge_candidate_pending on merge_candidate (created_at) where status = 'PENDING';
