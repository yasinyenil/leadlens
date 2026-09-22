# ADR-0002: PostgreSQL 17 with PostGIS, pgvector, pg_trgm as the only datastore
- Status: Accepted · Date: 2026-09-22
## Context
The system needs relational data, geo queries (radius, polygon), fuzzy name matching, vector similarity and full-text search.
## Decision
Use one PostgreSQL 17 instance with PostGIS 3.5, pgvector 0.8 (HNSW), pg_trgm and unaccent, built as a custom image `infra/postgres/Dockerfile`. JobRunr and the Modulith event registry use the same DB.
## Alternatives considered
Neo4j for matching, Elasticsearch for search, Qdrant for vectors. Each works but adds operations and RAM, while Postgres covers all needs at < 1M rows.
## Consequences
One backup and one connection pool. Queries can combine geo + vector + text in SQL.
