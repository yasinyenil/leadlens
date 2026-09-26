# 12 — Compliance (GDPR / DSGVO, UWG, platform ToS)

> This is engineering guidance, not legal advice. Before real outreach at scale, have a lawyer or the IHK check the
> legitimate-interest assessment and the Art. 14 notice.

## What is personal data here
Names and business roles of persons (e.g. managing directors from an Impressum), personalised business emails (`max.muster@firma.de`)
and direct phone numbers. Company data (name, address, register number, generic `info@` and switchboard number) is not personal data, **except** for sole traders (e.K., freelancers), whose company data is also personal data.

## Legal basis and duties
| Topic | Implementation |
|---|---|
| Legal basis | Art. 6(1)(f) legitimate interest (B2B prospecting). Balancing test in [`docs/legal/lia.md`](legal/lia.md) (template, S3-08) |
| Data minimisation | `person` has name, role, org, LinkedIn URL (manual), `last_confirmed_at`. Nothing private (no birthday, private address, photos) |
| Provenance | `field_provenance` for every field → you can always answer "where did you get my data?" |
| Art. 14 information | Must be given within one month of collection, or at first contact at the latest. [`docs/legal/art14-notice.md`](legal/art14-notice.md) (S3-08): a short German text for the first letter or call and the full notice to link; record the contact as a lead activity |
| Objection / erasure (Art. 21 / 17) | Subject request endpoint deletes the person + contacts and adds them to the suppression list (hashed) so they are never re-collected |
| Access (Art. 15) | Subject request `EXPORT` → JSON with all data + sources |
| Retention | See 07 retention table: applied nightly by `compliance.RetentionJob`, every run audited as `RETENTION_RUN` (S3-04) |
| Security | Local only, DB password in `.env`, disk encryption (BitLocker) on the PC, backups on encrypted storage |
| Processing records (Art. 30) | [`docs/legal/ropa.md`](legal/ropa.md) (S3-08): prospecting and system operation, with the Art. 32 measures |

## UWG §7 — outreach rules (shown as badges in the UI)
| Channel | B2B rule | UI badge |
|---|---|---|
| Email / newsletter | Requires **prior express consent** → cold email not allowed | 🔴 "Email: consent required" |
| Phone call to a business | Allowed only with *presumed* consent (a concrete, likely interest of the recipient) | 🟠 "Call: only with concrete relevance" |
| Letter (post) | Generally allowed | 🟢 |
| LinkedIn InMail / connection request | Platform rules apply, no automation | 🟢 manual |
| Contact form | Treated like email → caution | 🟠 |
The product deliberately has **no bulk-send feature**.

## Platform ToS
See the excluded sources in 08. The `PoliteHttpClient` enforces robots.txt for crawled websites (documented APIs follow their own usage policy, ADR-0014), the rate limits and an identifying User-Agent with a contact email, so site owners can reach you.
Overpass/Nominatim usage policies: fair use, caching, attribution (footer + exports).

## Suppression list and exports (S3-02)
- `suppression_entry` stores only `SHA-256(kind:normalised value)` (`compliance.SuppressionKeys`), so the list does not
  itself become a list of the people who objected. Normalised: domain without scheme, path and `www.`; email and
  names lower-cased; phone digits and `+`; register entry as `court|number`; a person as `full name|organization id`.
- Every CSV export applies it: a company matching by DOMAIN or ORG_REGISTER is left out, a matching EMAIL, PHONE or
  PERSON_NAME_ORG is removed from its row. The export says how many companies were left out.
- Every exported lead gets an `EXPORT` activity with the author: what left the system, and when, stays answerable.
- The export carries a Sources column per row (e.g. "OpenStreetMap contributors (ODbL); Bundesagentur für Arbeit"),
  which is the attribution the source licences ask for.
- CSV injection: a cell starting with `=`, `+`, `-`, `@`, tab or CR gets a leading `'`, because company names and
  addresses come from the web and must not become formulas in someone's spreadsheet.
- Entries are created by the suppression list UI and the subject requests (S3-03, S3-05).

## Suppression in the pipeline (S3-03)
- Settings → Suppression list adds a domain, email address, phone number or register entry with a reason; a person at a
  company is added through the API and the subject requests (S3-05). Only the hash and a masked hint (`rh…er.de`,
  `in…@rheinlager.de`, `+49 … 23`, `Krefeld HRB …34`, initials for a person) are stored, plus who added it and when.
- The pipeline checks the list before storing (`OrganizationService.upsert`): a company matching by DOMAIN (its
  registrable domain or its website's host) or ORG_REGISTER is not stored at all, and no lead is created; a matching
  email, phone or person is dropped from an otherwise stored company. The log says that something was suppressed, never
  what.
- Adding an entry does not delete what is already stored: that is the subject request's job (S3-05). From then on the
  value is neither collected again nor exported.
- `SUPPRESSION_ADDED` / `SUPPRESSION_REMOVED` audit events record who, when, the entry id and its kind.

## Subject requests (S3-05)
Settings → Subject requests, or `POST /compliance/subject-requests`. Every module that stores personal data answers
for its own tables through `shared.subject.PersonalDataHolder`:

| Holder | Access (EXPORT) | Erasure (DELETE) |
|---|---|---|
| `person` (organization) | The person rows with company, role, last confirmation, their contact points and the sources (page, time, evidence line); company contacts with the given email | Person and personal contact points deleted, the provenance rows naming them deleted, the email address deleted wherever stored |
| `leadActivity` (lead) | Notes, calls and meetings on the leads of their companies that mention the name or email | The mention is replaced by `[removed]`; the entry stays, as the company's sales history is not the person's data |
| `rawDocument` (collection) | The stored pages the person was read from, or that contain the email: source, URL, fetch time | The stored copy is emptied (hash kept, as after 90 days of retention) |

- Access by name looks at every company, so namesakes show up and the operator picks the right one. Erasure by name
  needs the company (`organizationId`); erasure by email reaches wherever the address is stored.
- After erasure the name is suppressed at every company the person was found at (`PERSON_NAME_ORG`), and the email
  address everywhere (`EMAIL`), so the pipeline does not collect them again. All in one transaction.
- The audit log (`SUBJECT_EXPORT`, `SUBJECT_DELETE`) keeps counts only: a log of who asked would itself be personal
  data about people who objected.
