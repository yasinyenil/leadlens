# 02 — Architecture

Style: **modular monolith** (Spring Modulith) + Angular SPA + PostgreSQL + native Ollama.
See ADR-0001 for why this is not built as microservices.

## C4 level 1 — System context
```mermaid
flowchart LR
  U[Operator<br/>browser] -->|HTTPS| LL[LeadLens]
  LL -->|Overpass QL| OSM[(OpenStreetMap<br/>Overpass API)]
  LL -->|REST| BA[(BA Jobsuche API)]
  LL -->|HTTP, robots.txt| WEB[(Company websites)]
  LL -->|geocode 1 rps| NOM[(Nominatim)]
  LL -.->|optional, Phase 3| GP[(Google Places API)]
  LL -->|localhost:11434| OL[Ollama<br/>local LLM on GPU]
```

## C4 level 2 — Containers
```mermaid
flowchart TB
  subgraph PC[Developer PC — Windows 11 + WSL2 + Docker Desktop]
    FE[Angular 22 SPA<br/>nginx :80 / ng serve :4200]
    BE[Spring Boot 4.1 app :8080<br/>REST + JobRunr workers<br/>JobRunr dashboard :8000]
    DB[(PostgreSQL 17<br/>PostGIS + pgvector + pg_trgm :5432)]
    OL[Ollama native :11434<br/>qwen3.5:2b-q4_K_M + nomic-embed-text]
    PR[Prometheus :9090]
    GR[Grafana :3000]
  end
  FE -->|/api/v1 JSON, session cookie| BE
  BE -->|JDBC / JPA| DB
  BE -->|Spring AI| OL
  PR -->|/actuator/prometheus| BE
  GR --> PR
```
Ollama runs **natively on Windows** (not in Docker) so it has direct access to the GTX 1650 without GPU passthrough setup.
Containers reach it through `host.docker.internal:11434`.

## Backend modules (Spring Modulith, package root `dev.leadlens`)
| Module | Responsibility | Publishes events | Listens to |
|---|---|---|---|
| `campaign` | Campaigns, keyword expansion, region, schedule, taxonomy | `CampaignRunStarted` | — |
| `collection` | Source connectors, polite HTTP, raw document storage | `RawDocumentStored` | `CampaignRunStarted` |
| `extraction` | HTML→text, rule extractors, `LlmGateway`, categorization, embeddings | — | — (called directly, ADR-0012) |
| `organization` | Organizations, locations, persons, contacts, signals, entity resolution, geocoding | `OrganizationUpserted`, `SignalDetected`, `OrganizationClassified`, `OrganizationsMerged` | `RawDocumentStored` |
| `scoring` | Fit + intent scoring per campaign; reads facts through `organization.OrganizationFacts` and `campaign.CampaignScoring` | `LeadScored` | `OrganizationUpserted`, `SignalDetected`, `OrganizationClassified` |
| `lead` | Lead status, notes, export, search API; nightly rescoring (calls `scoring.LeadScorer`) | — | `LeadScored`, `OrganizationUpserted`, `OrganizationsMerged` |
| `compliance` | Suppression list (read API `compliance.Suppressions`, S3-02), retention job (runs every module's `shared.retention.RetentionTask`, S3-04), subject requests (every module's `shared.subject.PersonalDataHolder`, S3-05), audit | — | all "stored" events (suppression check) |
| `shared` | `PoliteHttpClient`, geo utils, time, IDs, error handling, the `RetentionTask` and `PersonalDataHolder` interfaces each module implements for its own tables | — | — |

### Allowed dependency direction (ADR-0012)
`extraction` is a **leaf**: it depends only on `shared` and never reads campaign, organization or lead data. Everything it
needs is passed in as arguments, including the taxonomy categories it classifies against. Orchestration belongs to the
module that owns the data: `campaign` calls the gateway for keyword expansion and taxonomy proposals, `organization`
calls it for extraction, categorization and embeddings after entity resolution (the order in doc 09). So categorization
and embedding *execute* in `extraction` but are *triggered* by `organization`.
```
campaign → extraction        organization → {campaign, extraction}        every module → shared
```
Cross-module access is limited to a module's top-level package or a package published with `@NamedInterface`
(`extraction.llm`). `shared` is an open module. `ModularityTests` enforces this.

Events are persisted by Spring Modulith's **Event Publication Registry** (JDBC table), so if the app
crashes in the middle of a pipeline, the unfinished work is picked up again on restart.
This is the transactional outbox pattern with no extra infrastructure.

## Data flow (one campaign run)
```mermaid
sequenceDiagram
  participant S as JobRunr scheduler
  participant C as collection
  participant X as extraction
  participant O as organization
  participant SC as scoring
  S->>C: CampaignRunRequested(campaignId)
  C->>C: Overpass / Jobsuche / CSV → raw_document (dedup by content_hash)
  C-->>O: RawDocumentStored
  O->>X: map / extract this document (rules first, LLM second)
  X-->>O: OrganizationCandidate (validated)
  O->>O: entity resolution → merge or create; geocode; enqueue website crawl
  O-->>SC: OrganizationUpserted / SignalDetected
  SC->>SC: score = fit(0-60) + intent(0-40)
```
Website crawling is a second loop: `organization` enqueues a `WebsiteCrawlJob` for each new domain.
The crawl stores `raw_document`s (source `WEBSITE`), and those documents run through the same extraction path.

## Job execution (JobRunr)
| Queue / job | Concurrency | Notes |
|---|---|---|
| `ScheduledCampaignRunJob` (recurring `campaign-run-<id>`, cron per campaign, Europe/Berlin) | 1 per campaign | Starts the same run as "Run now" (`triggered_by = schedule`); skipped, not retried, while the last run is still going (S2-08) |
| `OverpassQueryJob` | 1 | Overpass fair use |
| `JobsucheFetchJob` | 1 | 1 request/s |
| `WebsiteCrawlJob` | 4 | per-host limit 1 request/5 s enforced by `PoliteHttpClient` |
| `WebsiteExtractionJob` (one legal notice, S3-15) | **1** | Only one model fits in 4 GB VRAM, so the job takes a lock: parallel readings would only queue inside Ollama and hold their workers. Enqueued by `RawDocumentListener` instead of being read on the listener's thread, which held a transaction — and a pooled connection — for the whole minute a reading takes |
| `EmbeddingJob` | 1 | Runs after the extraction batch (model swap) |
| `GeocodingJob` (every 15 min) | 1 | organization: Nominatim for locations without coordinates, 100 per run at 1 req/s (S2-09) |
| `RescoringJob` (daily 02:40) | 1 | lead: rescores every lead of active campaigns (signals age out) |
| `RetentionJob` (daily 03:30) | 1 | compliance: runs every `RetentionTask` (docs/07), each in its own transaction; one `RETENTION_RUN` audit event with the counts (S3-04) |
| `BackupJob` | — | `backup` container runs pg_dump daily |

## Cross-cutting
- **Security:** Spring Security session login (single admin user from env), CSRF cookie + Angular XSRF header, CORS disabled (same origin via proxy). ADR-0009.
- **Errors:** RFC 9457 ProblemDetail; global `@RestControllerAdvice`.
- **Observability (S3-06):** Actuator, Micrometer → Prometheus → Grafana. `/actuator/prometheus` needs the bearer token `LEADLENS_METRICS_TOKEN` (Prometheus) or a logged-in session: the HTTP metrics name the hosts being researched. Custom metrics: `leadlens_documents_total{source}`, `leadlens_leads{campaign,status}` (gauge, read once a minute), `leadlens_llm_latency_seconds{purpose,model,outcome}`, `leadlens_http_*{host}` (S1-03), `leadlens_retention_rows_total{rule}` / `leadlens_retention_failures_total{rule}`, plus JobRunr's `jobrunr_jobs_by_state`. The dashboard `infra/observability/grafana/dashboards/leadlens.json` is provisioned with its data source; `ObservabilityDashboardTest` fails the build when it queries a metric the backend does not export. Structured JSON logs (Boot's built-in structured logging, ECS format).
- **Config:** `application.yml` + profiles `dev`, `test`, `docker`; secrets only from env/.env.
