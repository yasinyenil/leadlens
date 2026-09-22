# 01 — Vision & Scope

## Problem
Finding B2B prospects (organizations, their locations, decision-makers and buying signals) for a
given market ("warehouse", "cold storage", "dental labs", …) is manual work spread over maps,
job boards, registers and company websites. The data is duplicated, inconsistent and quickly outdated.

## Vision
A self-hosted platform on one PC: **keyword + region in, qualified and deduplicated leads out**,
refreshed on a schedule, categorized by a local LLM, and compliant with GDPR and German UWG.

## Primary user
One operator (the owner): a developer/marketer who defines campaigns, reviews leads and contacts
them manually. Multi-user is out of scope for v1 (the data model does not prevent it later).

## Example
Campaign "Warehouse NRW": keyword `warehouse`, region `DE-NW`, sources OSM + Jobsuche + websites,
schedule nightly 02:00. Result: ~1–3k organizations with category (e.g. *3PL*, *E-commerce fulfilment*,
*Cold storage*, *Manufacturer own warehouse*), WZ industry code, locations on a map, Impressum
contacts, managing directors (business role only), open warehouse job postings as intent
signals, and a score from 0 to 100.

## In scope (v1.0)
| Area | Included |
|---|---|
| Campaigns | Keyword set (LLM-expanded, user-approved), region (Bundesland, city + radius, or polygon), sources, cron schedule, taxonomy |
| Collection | OSM Overpass, BA Jobsuche API, company websites (max 5 pages/domain), CSV import, manual entry; Google Places (optional, Phase 3) |
| Processing | HTML→text, rule extractors, LLM structured extraction, categorization, embeddings, geocoding, entity resolution |
| Search | Filters, full-text, semantic ("companies like this"), geo radius/map |
| Leads | Score, status pipeline (New → Qualified → Contacted → Won/Lost/Disqualified), notes, CSV export |
| Compliance | Source per field, retention jobs, suppression list, subject export/delete, contact-rule hints |
| Ops | Docker Compose, backups, metrics/dashboards, job dashboard |

## Out of scope (v1.0), with reasons
| Excluded | Reason |
|---|---|
| LinkedIn / Xing / Indeed / Google Maps scraping | ToS violations, account bans, legal risk. LinkedIn URL can be entered manually. |
| Automated email or message sending | UWG §7 requires prior consent for B2B email advertising. |
| Cloud LLMs | Privacy and cost. The design goal is local AI. |
| Multi-tenant SaaS, billing | Not needed for a single operator. |
| Mobile app | Responsive web is enough. |

## Success criteria for v1.0
1. A new campaign produces a first lead list in **< 30 minutes** (OSM + rules). The LLM enrichment then completes overnight.
2. Extraction accuracy on the golden set (50 Impressum pages) is **≥ 90 %** for company name, address and register number, and **≥ 80 %** for managing director and category.
3. Duplicate rate among top-100 leads **< 3 %**.
4. Zero ToS-violating requests. Every stored field has a source.
5. The repository is portfolio-ready: README, ADRs, CI green, test coverage ≥ 70 % on the backend domain.
