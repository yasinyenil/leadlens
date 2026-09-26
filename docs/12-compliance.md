# 12 — Compliance (GDPR / DSGVO, UWG, platform ToS)

> This is engineering guidance, not legal advice. Before real outreach at scale, have a lawyer or the IHK check the
> legitimate-interest assessment and the Art. 14 notice.

## What is personal data here
Names and business roles of persons (e.g. managing directors from an Impressum), personalised business emails (`max.muster@firma.de`)
and direct phone numbers. Company data (name, address, register number, generic `info@` and switchboard number) is not personal data, **except** for sole traders (e.K., freelancers), whose company data is also personal data.

## Legal basis and duties
| Topic | Implementation |
|---|---|
| Legal basis | Art. 6(1)(f) legitimate interest (B2B prospecting). Document the balancing test in `docs/legal/lia.md` (template in S3-08) |
| Data minimisation | `person` has name, role, org, LinkedIn URL (manual), `last_confirmed_at`. Nothing private (no birthday, private address, photos) |
| Provenance | `field_provenance` for every field → you can always answer "where did you get my data?" |
| Art. 14 information | Must be given within one month of collection, or at first contact at the latest. Template text in `docs/legal/art14-notice.md` (S3-08), linked on first contact |
| Objection / erasure (Art. 21 / 17) | Subject request endpoint deletes the person + contacts and adds them to the suppression list (hashed) so they are never re-collected |
| Access (Art. 15) | Subject request `EXPORT` → JSON with all data + sources |
| Retention | See 07 retention table |
| Security | Local only, DB password in `.env`, disk encryption (BitLocker) on the PC, backups on encrypted storage |
| Processing records (Art. 30) | One-page record in `docs/legal/ropa.md` (S3-08) |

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
