# Legitimate interest assessment (LIA) — LeadLens B2B prospecting

> Template (S3-08), not legal advice. Fill in `[…]`, have it reviewed, sign and date it. Review at least yearly and
> whenever sources, fields or periods change.

| | |
|---|---|
| Controller | [Company name, legal form, address] |
| Responsible person | [Name, role] |
| Data protection officer | [Name and contact, or "not required (Art. 37 GDPR, § 38 BDSG): fewer than 20 persons process personal data"] |
| Processing | Researching business prospects with LeadLens (record: [ropa.md](ropa.md), activity 1) |
| Date / version | [YYYY-MM-DD] / 1 |

## 1. Purpose test — is there a legitimate interest?
- **Interest.** Finding companies that may need [our product / service], and the person responsible for the topic
  there, so we can offer it by letter or a call with a concrete reason. Direct marketing can be a legitimate interest
  (Recital 47 GDPR).
- **Lawful.** Contact follows UWG § 7: no advertising emails without prior consent, phone calls only with presumed
  consent based on a concrete, likely interest of the company, letters are allowed. LeadLens has no bulk sending,
  and shows these rules as badges on every contact (docs/12).
- **Specific and real.** The interest is defined per campaign (keywords, region, categories), not "any company".

## 2. Necessity test — is the processing necessary for it?
- **Mostly company data.** The research is about organisations: name, address, register entry, website, generic
  contacts, job postings as buying signals. This is not personal data, except for sole traders (e.K., freelancers).
- **Personal data kept to the minimum** needed to address the right person instead of an anonymous switchboard:
  - name and business role of persons named in an Impressum (e.g. managing directors, § 5 DDG);
  - a personalised business email or direct phone number, when the company publishes it;
  - a LinkedIn profile URL, only if entered by hand.
  No private data: no private address, birthday, photo, private social media (docs/12, `person` has only name, role,
  organisation, sources).
- **No less intrusive way** with the same result: buying address lists moves the same processing to a broker, with
  less control over sources and accuracy; asking every company's switchboard first does not scale and still needs
  the company data.
- **Sources are public and meant to be read:** the Impressum is published by legal obligation so that one can find
  who is responsible; OpenStreetMap and the Bundesagentur für Arbeit publish their data for reuse under their terms.
  Excluded are sources whose terms forbid automated collection (LinkedIn, Xing, Indeed, Google Maps/Search; docs/08).

## 3. Balancing test — do the person's interests override ours?
| Factor | Assessment |
|---|---|
| Nature of the data | Business contact data in a professional role; no special categories (Art. 9), no data about private life |
| Source | Published by the company itself (Impressum, website), or public registers and job boards |
| Reasonable expectations | A managing director named in an Impressum can expect to be contacted about business matters in that role (Recital 47: relationship through the role); not to be profiled privately |
| Impact | A letter or a relevant call they can decline; no decision with legal or similarly significant effect (Art. 22): the score ranks companies for the operator, a person decides whether to contact |
| Vulnerable persons | None: adults in professional roles |
| Scale | One operator, regional campaigns, a few thousand companies; no sale or sharing of the data |

### Safeguards LeadLens implements
| Safeguard | Where |
|---|---|
| Provenance of every field: where and when it was read, with the evidence line | `field_provenance`, organisation profile |
| Information at the first contact (Art. 14), at the latest within one month | [art14-notice.md](art14-notice.md) |
| Objection and erasure in one step; the person is then suppressed (hashed) so they are never collected again | Settings → Subject requests, `POST /compliance/subject-requests` (S3-05) |
| Access: everything stored about a person, with sources, as a JSON answer | same (EXPORT) |
| Suppression list for domains, emails, phones, register entries, persons at a company; checked on collection and export | Settings → Suppression list (S3-02, S3-03) |
| Retention: raw pages emptied after 90 days; persons unconfirmed and without sales activity for 12 months deleted; job postings after 18 months; LLM logs after 180 days | nightly retention job (docs/07, S3-04) |
| No bulk email, no automated messages; UWG hints on every contact | product scope (docs/01, docs/12) |
| Local processing only: database and language model on the operator's PC, no cloud AI | ADR-0004, docs/04 |
| No personal data in logs, metrics or audit entries | CLAUDE.md rules, S3-05/S3-06 |
| Access control: single login, session + CSRF; metrics behind a token | ADR-0009, S3-06 |

## 4. Result
[ ] The legitimate interest is not overridden, with the safeguards above. Processing may start.
[ ] Not balanced: [what must change first].

Conditions: [e.g. "call only when the campaign's reason fits the company", "no email contact without consent"].

Signed: [Name], [role], [date]. Next review: [date, at most 12 months later].
