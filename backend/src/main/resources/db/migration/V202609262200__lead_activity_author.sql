-- S3-01: who wrote a note or changed a status. One operator today (ADR-0009), but the history should say so when
-- Keycloak brings more (docs/13 icebox).
alter table lead_activity add column created_by text;
