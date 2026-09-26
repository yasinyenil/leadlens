-- S2-04: which organizations need a new embedding (docs/09 §6).
-- Anything that changes the embedded text (a sighting, a classification, a new job posting) sets embedding_stale;
-- the EmbeddingJob then rebuilds the text and calls the model only when its hash differs from embedding_hash.
alter table organization add column embedding_stale boolean not null default true;
alter table organization add column embedding_hash text;
create index ix_org_embedding_stale on organization (updated_at) where embedding_stale and merged_into is null;
