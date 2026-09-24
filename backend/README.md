# backend

Spring Boot 4.1 / Java 25 modular monolith (created by story **S0-02**). Architecture: `docs/02-architecture.md`.

## Commands
| Task | Command |
|---|---|
| Unit tests (no Docker needed) | `./gradlew test` |
| Integration tests (Testcontainers, needs Docker) | `./gradlew integrationTest` |
| Format Java | `./gradlew spotlessApply` |
| Full check (format + unit tests) | `./gradlew check` |
| Coverage report (`build/reports/jacoco`) | `./gradlew test integrationTest jacocoTestReport` |
| Export OpenAPI spec to `api/openapi.yaml` (needs Docker) | `./gradlew exportOpenApi` |
| LLM smoke test against the real Ollama (needs Ollama + Docker) | `./gradlew llmSmoke` |
| Run locally (profile `dev`) | `docker compose -f ../infra/docker-compose.yml up -d`, then `./gradlew bootRun` |

## Layout
- `src/main/java/dev/leadlens/<module>`: one Spring Modulith module per package (`campaign`, `collection`,
  `extraction`, `organization`, `scoring`, `lead`, `compliance`, `shared`). Only the top-level package is a module's API;
  `internal` sub-packages are private. `ModularityTests` checks this and writes diagrams to `build/spring-modulith-docs`.
- `src/main/resources/application.yml`: shared config plus the profiles `dev`, `test` and `docker`, and the LLM profile map
  (`LEADLENS_LLM_PROFILE` = `tiny` | `small` | `medium` | `large` | `fake`, see `docs/04-infrastructure.md`).
- Versions are pinned in `gradle/libs.versions.toml`.

## Profiles
| Profile | Datasource | Notes |
|---|---|---|
| `dev` (default) | `localhost:5432`, credentials from the repo-root `.env` (imported automatically) | JobRunr dashboard on :8000 |
| `test` | Testcontainers, built from `infra/postgres/Dockerfile` | JobRunr server and dashboard off |
| `docker` | `postgres:5432` (compose `app` profile) | ECS JSON logs |

All tables live in the `leadlens` schema (`search_path = leadlens, public`). This includes the JobRunr tables and the Modulith
`event_publication` table.
