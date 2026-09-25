# LeadLens

> Keyword-driven B2B lead intelligence platform. Type a keyword such as **"warehouse"** and a region such as **"NRW"**. LeadLens then collects organizations, locations, business contacts and buying signals from open and legal sources, categorizes them with a **local LLM**, merges duplicates, scores them and presents them in an Angular dashboard.

**Stack:** Java 25 · Spring Boot 4.1 · Spring Modulith · Spring AI 2.0 (Ollama) · PostgreSQL 17 + PostGIS + pgvector · JobRunr · Angular 22 · Docker Compose · GitHub Actions

## Why
Sales and marketing research is usually manual copy-paste from maps, job boards and company websites. LeadLens automates that research **without scraping platforms that forbid it** and **without sending data to a cloud AI**: everything runs on one developer PC.

## Features (target v1.0)
- Campaigns: keyword + region + sources + schedule
- Collectors: OpenStreetMap (Overpass), Bundesagentur für Arbeit job search, company websites (Impressum/Kontakt), CSV import, optional Google Places API
- Local-LLM extraction into a strict JSON schema, with a rules-first strategy
- Categorization: campaign taxonomy + German WZ 2008 industry code
- Entity resolution (register number, domain, phone, fuzzy name + geo distance)
- Semantic search (pgvector) and geo search (PostGIS)
- Lead scoring (fit + intent), lead status pipeline, notes, CSV export
- GDPR tooling: source tracking, retention jobs, suppression list, subject export/delete

## Quick start
Start Docker Desktop and Ollama, then:
```bash
./scripts/dev.sh start
```
That brings up Postgres, the backend and the frontend together, prints the URLs and the login,
and **Ctrl+C stops all of them**. The backend runs natively when a JDK 25+ is on the PATH, otherwise in a
container. Other subcommands: `stop` (clean up leftovers), `status`, `logs`.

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

## License
MIT. OpenStreetMap data © OpenStreetMap contributors, ODbL.
