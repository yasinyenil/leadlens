# LeadLens

> Keyword-driven B2B lead intelligence platform. Type a keyword such as **"warehouse"** and a region such as **"NRW"**. LeadLens then collects organizations, locations, business contacts and buying signals from open and legal sources, categorizes them with a **local LLM**, merges duplicates, scores them and presents them in an Angular dashboard.

**Stack:** Java 25 · Spring Boot 4.1 · Spring Modulith · Spring AI 2.0 (Ollama) · PostgreSQL 17 + PostGIS + pgvector · JobRunr · Angular 22 · Docker Compose · GitHub Actions

![A tour: sign in, dashboard, leads filtered by city, a company profile, qualifying the lead](docs/images/tour.gif)

*Demo data is fictional ([scripts/demo-data.sql](scripts/demo-data.sql)).* How it was built and what was learned:
**[the case study](docs/case-study.md)**.

## Why
Sales and marketing research is usually manual copy-paste from maps, job boards and company websites. LeadLens automates that research **without scraping platforms that forbid it** and **without sending data to a cloud AI**: everything runs on one developer PC.

## Features (v1.0)
- **Campaigns:** keyword + region (Bundesland or radius) + sources + cron schedule; the local LLM suggests similar
  terms, OSM tags and a category taxonomy, and only what the operator ticks is used
- **Collectors:** OpenStreetMap (Overpass), Bundesagentur für Arbeit Jobsuche, company websites (Impressum, contact),
  Wikidata, CSV import, optional Google Places (`place_id` only) — each within its operator's terms
- **Extraction:** rules first, the local LLM second, into a strict JSON schema; every field keeps its source and
  evidence line
- **Organizations:** entity resolution (register, domain, phone, fuzzy name + distance) with a review queue,
  WZ 2008 industry codes, geocoding, semantic search (pgvector) and a map (PostGIS)
- **Leads:** fit + intent score with an explanation, status pipeline, notes and calls, CSV export
- **GDPR:** provenance per field, suppression list (hashed), retention job, subject access and erasure, legal
  templates ([docs/legal](docs/legal))
- **Operations:** Docker images, Prometheus + Grafana dashboard, audit log, English and German UI

## Screenshots
| Dashboard | Leads |
|---|---|
| ![Dashboard with key figures, leads by status and new leads per day](docs/images/dashboard.png) | ![Leads table with category, city, score and status](docs/images/leads.png) |
| **Company profile** | **Settings: suppression list and subject requests** |
| ![Company profile with sales panel, legal identity, contacts and job posting signals](docs/images/organization.png) | ![Settings with the suppression list and subject requests](docs/images/settings.png) |

## Architecture at a glance
A modular monolith ([ADR-0001](docs/adr/0001-modular-monolith.md)): Spring Modulith modules that talk through events,
one PostgreSQL, a local LLM, and an Angular SPA behind nginx. Details and C4 diagrams: [docs/02](docs/02-architecture.md).

```mermaid
flowchart LR
  subgraph Sources
    OSM[OpenStreetMap]
    BA[BA Jobsuche]
    WEB[Company websites]
    WD[Wikidata]
    CSV[CSV import]
  end
  subgraph LeadLens[Spring Boot 4.1 · Spring Modulith]
    C[campaign] -- CampaignRunStarted --> COL[collection<br/>PoliteHttpClient]
    COL -- RawDocumentStored --> ORG[organization<br/>entity resolution · geocoding]
    ORG -- calls --> EX[extraction<br/>rules → LLM gateway]
    ORG -- OrganizationUpserted / SignalDetected --> SC[scoring]
    SC -- LeadScored --> L[lead<br/>status · notes · export]
    CO[compliance<br/>suppression · retention · subject requests]
  end
  Sources --> COL
  EX --> OL[Ollama<br/>local LLM]
  LeadLens --> DB[(PostgreSQL 17<br/>PostGIS · pgvector)]
  UI[Angular 22 SPA] -- /api/v1 --> LeadLens
```

## Quick start
Start Docker Desktop and Ollama, then:
```bash
./scripts/dev.sh start
```
That brings up Postgres, the backend and the frontend together, prints the URLs and the login,
and **Ctrl+C stops all of them**. The backend runs natively when a JDK 25+ is on the PATH, otherwise in a
container. Other subcommands: `stop` (clean up leftovers), `status`, `logs`.

The UI exists twice while the React one is on trial next to the Angular one (ADR-0015). `start` runs the React
frontend (`frontend-react/`, http://localhost:5173); `start angular` runs the Angular one (`frontend/`, port 4200).

On Windows, use the wrapper from PowerShell or cmd:
```powershell
.\scripts\dev.cmd start
```
Typing `dev.sh start` there does not run the script: Windows hands `.sh` files to whatever is registered for the
extension, which is usually an editor. `dev.cmd` passes it to Git Bash instead. Git Bash itself takes
`./scripts/dev.sh start` directly.

Once, before the first run:
```bash
ollama pull qwen3.5:2b-q4_K_M && ollama pull nomic-embed-text
```
Full setup instructions: [docs/05-dev-environment.md](docs/05-dev-environment.md).

## Documentation
| # | Document | Content |
|---|---|---|
| 01 | [Vision & scope](docs/01-vision-and-scope.md) | Goals, users, in/out of scope, success criteria |
| 02 | [Architecture](docs/02-architecture.md) | C4 diagrams, modules, data flow |
| 03 | [Tech stack](docs/03-tech-stack.md) | Pinned versions and why each was chosen |
| 04 | [Infrastructure](docs/04-infrastructure.md) | Containers, ports, hardware sizing, LLM profiles, backup |
| 05 | [Dev environment](docs/05-dev-environment.md) | Windows + WSL2 setup, IDE, Claude Code |
| 06 | [Development process](docs/06-development-process.md) | Git, PRs, CI/CD, testing, Definition of Done |
| 07 | [Data model](docs/07-data-model.md) | Tables, indexes, retention |
| 08 | [Data sources](docs/08-data-sources.md) | Endpoints, limits, legal status per source |
| 09 | [Processing pipeline](docs/09-pipeline.md) | Extraction, categorization, matching, scoring |
| 10 | [REST API](docs/10-api.md) | Endpoints and conventions |
| 11 | [Frontend](docs/11-frontend.md) | Angular structure, pages, state |
| 12 | [Compliance](docs/12-compliance.md) | GDPR, UWG §7, platform ToS |
| 13 | [Roadmap & backlog](docs/13-roadmap-backlog.md) | Phases, stories, acceptance criteria |
| 14 | [Risks](docs/14-risks.md) | Risk register |
| ADR | [Decision records](docs/adr/) | Every architectural decision with its rationale |
| — | [Legal templates](docs/legal/) | Legitimate interest assessment, Art. 14 notice, record of processing |
| — | [Case study](docs/case-study.md) | How LeadLens was built, the decisions and what went wrong |

## License
MIT. OpenStreetMap data © OpenStreetMap contributors, ODbL.
