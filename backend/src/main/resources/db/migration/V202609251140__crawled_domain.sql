-- S1-06: bookkeeping for the website crawler (docs/07, docs/08 §2).
-- The re-crawl rule ("at most once per 30 days per domain") needs a per-domain fact, and raw_document cannot
-- provide it: its rows are per page, deduplicated by hash, so an unchanged site stores nothing and would look
-- like it was never crawled.
create table crawled_domain (
  domain text primary key,                  -- registrable domain, lowercased (eTLD+1)
  seed_url text not null,
  last_crawled_at timestamptz,              -- null while the first crawl is still queued
  last_status text not null check (last_status in ('PENDING','SUCCEEDED','FAILED')),
  pages_stored int not null default 0,
  error text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create trigger crawled_domain_set_updated_at before update on crawled_domain
  for each row execute function set_updated_at();
create index ix_crawled_domain_due on crawled_domain (last_crawled_at);
