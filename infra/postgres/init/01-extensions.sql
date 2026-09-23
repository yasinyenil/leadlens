-- Runs once on first container start (empty volume).
-- The extensions are pinned to `public` on purpose: without SCHEMA, Postgres would install them into the
-- first existing schema of search_path, which is `leadlens` whenever POSTGRES_USER=leadlens ("$user").
-- The application uses search_path = leadlens, public (see backend/src/main/resources/application.yml).
CREATE SCHEMA IF NOT EXISTS leadlens;
CREATE EXTENSION IF NOT EXISTS postgis SCHEMA public;
CREATE EXTENSION IF NOT EXISTS vector SCHEMA public;
CREATE EXTENSION IF NOT EXISTS pg_trgm SCHEMA public;
CREATE EXTENSION IF NOT EXISTS unaccent SCHEMA public;
