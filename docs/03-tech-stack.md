# 03 — Tech Stack (pinned)

Rule: when the project is initialised (story S0-02 / S0-03), use the **latest patch release** of
each line below. Pin exact versions in `gradle/libs.versions.toml` and `package-lock.json`.
Dependabot then proposes upgrades weekly (see 06).

## Backend
| Concern | Choice | Version line | Why (and .NET analogue) |
|---|---|---|---|
| Language | Java (Eclipse Temurin) | **25 LTS** | Current LTS; records, pattern matching, virtual threads (≈ C# records, `switch` patterns, async I/O) |
| Framework | Spring Boot | **4.1.x** | Industry standard in DACH enterprise (≈ ASP.NET Core) |
| Modularity | Spring Modulith | **2.1.x** (Boot 4.1 line) | Enforced module boundaries, event registry/outbox, generated module docs |
| AI | Spring AI + Ollama starter | **2.0.x** | `ChatClient`, structured output with self-correction, `EmbeddingModel`, `PgVectorStore` (≈ Semantic Kernel) |
| Persistence | Spring Data JPA / Hibernate | Boot-managed (Hibernate 7) | ≈ EF Core |
| Geo | `hibernate-spatial` + JTS | Boot-managed | PostGIS `geography(Point,4326)` mapping (≈ NetTopologySuite) |
| Vectors | `hibernate-vector` | Boot-managed | `vector(768)` column mapping |
| Migrations | Flyway (+ `flyway-database-postgresql`) | Boot-managed | ≈ EF migrations, but SQL-first |
| Background jobs | JobRunr (`jobrunr-spring-boot-4-starter`) | **8.8.x** | Persistent jobs in Postgres, retries, cron, dashboard (≈ Hangfire) |
| HTTP client | Spring `RestClient` on JDK `HttpClient` | Boot-managed | ≈ `HttpClient` + typed clients |
| HTML parsing | jsoup | 1.23.x | Static HTML parsing and cleaning |
| robots.txt | crawler-commons | 1.6 | Correct robots.txt parsing |
| JS-rendered pages | Playwright for Java | latest | **Disabled by default**; enabled per domain only when needed |
| Phone numbers | libphonenumber | latest | Normalise to E.164 for matching |
| API docs | springdoc-openapi (Boot 4 line) | 3.1.x | `/v3/api-docs`, Swagger UI (≈ Swashbuckle) |
| Security | Spring Security | Boot-managed | Session login + CSRF |
| Observability | Actuator + Micrometer Prometheus registry | Boot-managed | Metrics, health |
| Testing | JUnit Jupiter, AssertJ, Mockito, Testcontainers (custom `infra/postgres` image: PostGIS + pgvector), Spring Modulith test, WireMock | Boot-managed / latest | ≈ xUnit, FluentAssertions, Moq, Testcontainers .NET |
| Build | Gradle Kotlin DSL + wrapper, version catalog | **9.7.x** | ≈ `dotnet` CLI + csproj |
| Quality | Spotless (palantir-java-format), JaCoCo | latest | Formatting and coverage gates |

## Frontend
| Concern | Choice | Version line | Why |
|---|---|---|---|
| Framework | Angular | **22.x** | Standalone, signals, zoneless by default. Widely used in German enterprise, which makes it a strong CV item next to React |
| Runtime | Node.js | **24 LTS** (24.19.0) | Angular 22 requires `^22.22.3 || ^24.15.0 || >=26` |
| UI | Angular Material + CDK | 22.x | Official, accessible, table/sort/paginator out of the box |
| Map | Leaflet | 1.9.x | OSM tiles, marker clustering (`leaflet.markercluster`) |
| Charts | Apache ECharts via `ngx-echarts` | latest | Dashboard KPIs, funnel, time series |
| API client | `@openapitools/openapi-generator-cli` (`typescript-angular`) | latest | Type-safe client generated from `api/openapi.yaml` |
| Unit tests | Vitest (Angular CLI default) | CLI-managed | Fast |
| E2E tests | Playwright Test | latest | 3–5 critical flows |
| Lint/format | angular-eslint + Prettier | latest | |

## Infrastructure
| Concern | Choice |
|---|---|
| Container runtime | Docker Desktop (WSL2 backend), Compose v2 |
| Database image | Custom: `postgis/postgis:17-3.5` + `postgresql-17-pgvector` (see `infra/postgres/Dockerfile`) |
| LLM runtime | Ollama for Windows (native, CUDA on GTX 1650) |
| Reverse proxy / static | nginx (alpine) for the built Angular app + `/api` proxy (compose profile `app`) |
| Metrics | Prometheus + Grafana (compose profile `observability`) |
| CI/CD | GitHub Actions; images pushed to GHCR |
| Dependency updates | Dependabot (gradle, npm, github-actions, docker) |

## Deliberately not used (see ADRs)
Kafka/RabbitMQ (Modulith events + JobRunr are enough for one node), Redis (no cache needed at this scale),
Elasticsearch (Postgres FTS + pg_trgm + pgvector cover search), Kubernetes (one PC), NgRx (signals are enough),
Lombok (records cover it, and it keeps the Java learning honest), cloud LLMs.
