-- S2-02: temporary staffing agencies (Personaldienstleister, Zeitarbeit). Their job postings fill someone else's
-- warehouse, so they must not count as the agency's own intent (docs/08 §3). The evidence for the flag is a
-- field_provenance row with field 'is_staffing_agency', like every other field.
alter table organization add column is_staffing_agency boolean not null default false;
