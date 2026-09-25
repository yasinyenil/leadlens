-- S1-08: provenance needs to be able to show its work.
-- docs/11 wants the profile page to explain every field with "source, date and the quote it came from", and docs/09
-- calls the quote the evidence. It is taken from the source text, never from the model, so it is also the record of
-- what the hallucination guard accepted.
alter table field_provenance add column evidence text;

-- The Impressum names the managing directors, and the same page is read again at every re-crawl. Without this the
-- second crawl would duplicate every person.
create unique index ux_person_organization_name on person (organization_id, full_name);
