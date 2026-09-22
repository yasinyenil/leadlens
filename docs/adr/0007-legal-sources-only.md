# ADR-0007: Only ToS-compliant, open or official data sources
- Status: Accepted · Date: 2026-09-22
## Context
LinkedIn, Google Maps and Indeed forbid scraping. Violations lead to bans and legal exposure, and they would also make the project unusable as a public portfolio piece.
## Decision
Collect only from OSM (Overpass), the BA Jobsuche API, company websites (robots.txt-compliant), Wikidata, the official Google Places API (optional) and user imports. Excluded sources are listed in doc 08 and CLAUDE.md.
## Consequences
Coverage is lower than aggressive scraping. The data is clean and defensible, and every field has provenance.
