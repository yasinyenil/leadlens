# 10 — REST API (v1)

Base `/api/v1`, JSON, session cookie auth, CSRF header `X-XSRF-TOKEN` on mutations.
Errors use RFC 9457 `application/problem+json`. Lists use `?cursor=&limit=` (default 50, max 200) and return `{items, nextCursor}`.
The contract is `api/openapi.yaml`, generated from code by springdoc and committed.

| Method | Path | Purpose |
|---|---|---|
| POST | `/auth/login` · `/auth/logout` · GET `/auth/me` | Session |
| GET/POST | `/campaigns` | List / create |
| GET/PATCH/DELETE | `/campaigns/{id}` | Read / update / archive. `scheduleCron` (S2-08): standard cron in Europe/Berlin (`0 2 * * *` = 02:00 nightly; six fields with seconds also accepted), at most hourly, `""` in a PATCH clears it; the view carries `nextRunAt` (null when manual only or not ACTIVE) |
| POST | `/campaigns/keywords:expand` | LLM keyword + OSM tag suggestions for `{seeds}`. Not per campaign and nothing stored: the wizard asks before the campaign exists (S1-11). 503 when the LLM is unreachable |
| PUT | `/campaigns/{id}/keywords` | Save approved keywords |
| POST | `/campaigns/taxonomy:propose` · GET/PUT `/campaigns/{id}/taxonomy` | Taxonomy. The proposal takes `{name, description, seeds}` and is not per campaign: the wizard asks before the campaign exists (S2-03). 503 when the LLM is unreachable |
| POST | `/campaigns/{id}/runs` | Trigger a run now (returns runId) |
| GET | `/campaigns/{id}/runs` · `/runs/{runId}` | Run history, stats |
| GET | `/runs?limit=` | The newest runs of every campaign, newest first (S3-16). What the dashboard shows before a campaign is picked, and how the UI sees that something is running (status RUNNING) |
| GET | `/campaigns/{id}/leads` | Leads: filters `status, minScore, category, q (full text), near=lat,lon&radiusKm, similarTo={orgId}, hasSignal` `category` (a category code of that campaign), `hasSignal` (only companies with at least one signal), sort `score|firstSeen`. Each item carries `score` and `scoreBreakdown` (`code, label, points, max, reason` per component, S2-06; empty = not scored yet) |
| GET | `/campaigns/{id}/leads.csv` | Export (S3-02): the list's filters, highest score first, ≤ 20,000 rows (else 400). UTF-8 with BOM, `;`, CRLF. Columns: Company, Legal form, Street, Postal code, City, Website, Phone, Email, Contact persons, Commercial register, Category, Score, Status, First seen, Sources. Suppression applied (company left out by DOMAIN / ORG_REGISTER; single EMAIL, PHONE, PERSON_NAME_ORG removed from the row); headers `X-LeadLens-Rows`, `X-LeadLens-Suppressed`; an `EXPORT` activity per exported lead |
| GET | `/campaigns/{id}/map` | GeoJSON FeatureCollection (lightweight) |
| GET | `/stats` | The same KPIs as below, over every campaign (S3-16): the dashboard opens with them |
| GET | `/campaigns/{id}/stats` | KPIs for the dashboard (S2-07): `leadsTotal`, `newLast7Days`, `qualified` (QUALIFIED, CONTACTED or WON), `scoredLeads`, `averageScore` (scored leads only, null if none), `byStatus` (all six statuses in pipeline order, zeros included), `newPerDay` (last 30 days by `first_seen_at` in Europe/Berlin, zeros included) |
| PATCH | `/leads/{id}` | Status change (S3-01): `{status}` one of NEW, QUALIFIED, CONTACTED, WON, LOST, DISQUALIFIED; writes a `STATUS_CHANGE` activity ("NEW → QUALIFIED"), the same status again writes nothing; returns the lead |
| POST · GET | `/leads/{id}/activities` | Notes/calls (S3-01): POST `{type: NOTE|CALL|MEETING, body ≤ 4000}` → 201; GET returns the history newest first, with the author. STATUS_CHANGE and EXPORT are written by the system only |
| GET | `/organizations/{id}/leads` | The leads of one organization, one per campaign, with campaign name, score, breakdown and status (S3-01); a merged id answers for the survivor |
| GET | `/organizations/{id}` | Full profile incl. locations, persons, contacts, signals, provenance, score breakdown |
| GET | `/organizations/{id}/similar?limit=` | Most similar organizations by embedding, best first, with the similarity (S2-04) |
| PATCH | `/organizations/{id}` | Manual corrections (S3-18): `name`, `legalForm`, `registerCourt`, `registerNumber`, `vatId`, `domain`, `description`, `employeeRange` (one of the schema's ranges), `staffingAgency`. Only the fields sent change; an empty string clears one. Every change is written to the provenance trail as MANUAL, which is also what stops a later crawl from overwriting it; renaming keeps the old name as an alias. Answers with the whole profile |
| POST · DELETE | `/organizations/{id}/contacts` · `/contacts/{contactId}` | Adds or removes a contact point (S3-18): `{type: PHONE\|EMAIL\|WEBSITE\|FAX\|FORM_URL, value, generic?}`. This is how the website no source found gets in. Answers with the whole profile; a contact of another organization is 404 |
| POST · DELETE | `/organizations/{id}/locations` · `/locations/{locationId}` | Adds or removes an address (S3-18): `{kind?, street?, postalCode?, city?, countryCode?}`, at least one of street, postal code or city. No coordinates are taken: the geocoding job looks them up within the quarter hour, which is what puts the company on the map |
| POST | `/organizations` | Manual create |
| GET | `/review/merge-candidates` · POST `/review/merge-candidates/{id}:merge|:reject` | ER review queue (S2-05): open pairs with both sides (name, address, domain, register, phones, sources) and the reason; `:merge` returns `{survivorId}`, `:reject` 204; a pair already decided is 409 |
| GET | `/review/unclassified?campaignId=` · PUT `/organizations/{id}/categories` | Categorization review; the PUT (`{campaignId, codes}`) is a manual decision the model never overwrites |
| POST | `/imports/csv` (multipart) · GET `/imports/{id}` · GET `/campaigns/{id}/imports` | CSV import with column mapping (S2-10): `file` (≤ 10 MB, else 413), `campaignId`, `sourceLabel`, `mapping` (JSON: LeadLens field → column; fields `name` (required), `website`, `street`, `postalCode`, `city`, `phone`, `email`, `description`), optional `delimiter`. Returns 201 with rows total / stored / unchanged / skipped and the first 20 problems; 400 names the missing column and lists the file's columns |
| GET/POST/DELETE | `/compliance/suppressions` | Suppression list (S3-03): GET newest first with kind, masked hint, reason, author, time; POST `{kind: DOMAIN|EMAIL|PHONE|ORG_REGISTER|PERSON_NAME_ORG, value, organizationId?, reason}` → 201 (register value as `court|number`, a person needs `organizationId`), 400 for an invalid value, 409 if already listed; DELETE `/{id}` → 204, 404 if unknown. Adding and removing are audited |
| POST | `/compliance/subject-requests` | `{type: EXPORT|DELETE, name, organizationId?, email?}` (S3-05). EXPORT → `{type, processedAt, holdings: {person, leadActivity, rawDocument}}`, each a list of records with their sources. DELETE → `{type, processedAt, deleted: {holder: rows}, suppressed: [hints]}`; needs `organizationId` or `email` (400 otherwise: the same name at another company is someone else). Audited as `SUBJECT_EXPORT` / `SUBJECT_DELETE` with counts only |
| GET | `/system/llm` | Current profile, models, Ollama health, avg latency |
| GET | `/system/work` | Background work in progress (S3-16), meant to be polled every few seconds: `jobs` per kind (`WEBSITE_CRAWL`, `LEGAL_NOTICE_READING`, `EMBEDDING`, `GEOCODING`, `RESCORING`, `RETENTION`, `SCHEDULED_CAMPAIGN_RUN`, `OTHER`) with `enqueued`, `scheduled`, `processing`, `succeededLastDay`, `failedLastDay`; `running` (kind + since); `queuedRecords` and `oldestQueuedRecord` from the event registry. A kind with nothing to report in the last 24 h is left out |
