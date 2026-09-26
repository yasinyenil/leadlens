# Record of processing activities (Art. 30(1) GDPR) — template

> Template (S3-08), not legal advice. The exemption of Art. 30(5) for organisations under 250 employees does not apply,
> because prospecting is not occasional. Fill in `[…]` and keep this record current.

## Controller
| | |
|---|---|
| Name, address, contact | [Company, legal form, address, email, phone] |
| Representative / management | [Name] |
| Data protection officer | [Name, contact — or "not designated (Art. 37 GDPR, § 38 BDSG)"] |
| Last updated | [YYYY-MM-DD] |

## Activity 1 — B2B prospect research and sales follow-up (LeadLens)
| Item (Art. 30(1)) | Entry |
|---|---|
| (b) Purposes | Finding companies for [offer] and the responsible persons; ranking them; documenting contact attempts and their outcome (lead status, notes); answering subject requests |
| Legal basis | Art. 6(1)(f) GDPR, legitimate interest in direct marketing to businesses ([lia.md](lia.md)); Art. 6(1)(c) for the suppression list and subject-request records (duty to honour objections, Art. 21(3)) |
| (c) Data subjects | Persons named in company sources in a professional role (managing directors, contact persons); sole traders; the operator (login, audit) |
| (c) Data categories | Name, business role, company; published business email / direct phone; manually entered profile URL; provenance (source, URL, time, evidence line); sales notes about contacts; hashed suppression keys. No special categories (Art. 9), no private data |
| Sources (Art. 14(2)(f)) | Company websites (Impressum, contact, about), OpenStreetMap (Overpass), Wikidata (SPARQL, company items only), Bundesagentur für Arbeit Jobsuche API, CSV lists the operator is entitled to use, manual entry; optionally Google Places for discovery (`place_id` only) — details in docs/08 |
| (d) Recipients | None outside the controller. [IT service provider as processor, Art. 28, if any] |
| (e) Third-country transfers | None. Optional Places search sends search terms and regions to Google, no personal data (ADR-0008) |
| (f) Erasure periods | Stored page copies emptied after 90 days; persons deleted after 12 months without confirmation and without sales activity at their company; job-posting signals after 18 months; LLM call logs after 180 days; on objection immediately (only a hash is kept to prevent re-collection). Enforced by the nightly retention job (docs/07) |
| Information of data subjects | Art. 14 notice at first contact, at the latest within one month ([art14-notice.md](art14-notice.md)) |
| Automated decisions | None within Art. 22: companies are scored for ranking; a person decides about contact |

## Activity 2 — Operation and security of the system
| Item | Entry |
|---|---|
| Purposes | Operating LeadLens securely: login, audit log, backups, metrics |
| Legal basis | Art. 6(1)(f) (security of processing, Art. 32) |
| Data subjects | The operator |
| Data categories | Username, bcrypt password hash, session, audit events (actor, action, time; counts only for subject requests and retention); metrics without personal data |
| Recipients / transfers | None |
| Erasure periods | Audit log [e.g. 3 years]; backups: 7 daily dumps rotated (docs/04) |

## (g) Technical and organisational measures (Art. 32)
| Area | Measure |
|---|---|
| Confidentiality — access | Single operator account with bcrypt hash from `.env` (never in the repository); session cookie + CSRF token; no public endpoints except health (ADR-0009); metrics only with a bearer token (S3-06) |
| Confidentiality — location | Runs on the operator's PC via Docker Compose; database and language model local (no cloud LLM, ADR-0004); [disk encryption, e.g. BitLocker] |
| Confidentiality — minimisation | Only business role data about persons; no personal data in logs, metrics or audit details; suppression list stores hashes only |
| Integrity | Provenance per field; database constraints; every change to the suppression list and every subject request audited |
| Availability | Daily `pg_dump`, 7 kept ([backup location, encrypted]); restore runbook in docs/runbooks/backup-restore.md |
| Resilience / testing | Automated tests incl. end-to-end on every change (docs/06); container images rebuilt from source |
| Data subject rights | Access and erasure in one step with suppression (S3-05); objection honoured in collection and export |
| Deletion | Nightly retention job with an audit record per run (S3-04) |
| Outbound traffic | Polite HTTP client: identifying User-Agent with contact address, robots.txt for crawled sites, rate limits; sources with prohibitive terms excluded (docs/08) |
| Review | This record and the LIA reviewed [yearly], and when sources, fields or periods change |
