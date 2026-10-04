# 06 — Development Process

## Branching and commits
- **Trunk-based**: `main` is always releasable and protected (PR + green CI required, linear history).
- Branches: `feat/<story-id>-<slug>`, `fix/<slug>`, `docs/<slug>`, `chore/<slug>`.
- **Conventional Commits**: `feat(collection): add Overpass connector (S1-04)`, `fix(extraction): …`, `docs(adr): …`.
  The scope is the backend module name or `frontend`, `infra` or `ci`.
- **Squash merge** only. The PR title becomes the commit message.

## Work management
- The backlog of record is `docs/13-roadmap-backlog.md`. Mirror it to GitHub Issues + a GitHub Project board
  (columns: Backlog · Ready · In progress · Review · Done) using the S-IDs as issue titles.
- One story = one PR = (usually) one Claude Code session.
- Work in weekly iterations: pick 2–4 stories on Monday, then review and demo to yourself on Sunday, and update the roadmap.

## Definition of Ready (a story can start when…)
Acceptance criteria are written, dependencies are done, and any new decision has an ADR (at least `Proposed`).

## Definition of Done
See CLAUDE.md, same list. In short: acceptance criteria met, tests, CI green, docs/ADR updated, API client regenerated.

## Code review checklist (you reviewing Claude's PRs)
1. Does it stay inside its module? (`ModularityTests` green)
2. Are the tests meaningful (not just coverage), and are edge cases covered?
3. Is personal data kept out of the logs? Does outbound HTTP go through `PoliteHttpClient`?
4. Is the migration additive and reversible in spirit (no destructive change without a data plan)?
5. Did you understand every Java construct used? If not, ask Claude to explain in the PR. This is part of the learning goal.

## Testing strategy (test pyramid)
| Level | Tool | Scope | Runs where |
|---|---|---|---|
| Unit | JUnit + AssertJ + Mockito | Domain logic: normalisers, rule extractors, scoring, matching | everywhere (`./gradlew test`) |
| Module | Spring Modulith `@ApplicationModuleTest` | One module + its events | CI, local |
| Integration | Testcontainers (Postgres/PostGIS/pgvector image), WireMock for Overpass/Jobsuche/Nominatim/websites; every `@Tag("integration")` test starts with an empty database (`support.CleanDatabaseExtension`: waits for the event registry to drain, then truncates) | Repositories, migrations, connectors | CI, local (`./gradlew integrationTest`) |
| Architecture | `ApplicationModules.verify()` | Module boundaries | everywhere |
| LLM contract | `FakeChatModel` returning recorded JSON | Parsing, validation, retries | everywhere |
| **LLM quality eval** | `./gradlew extractionEval` against real Ollama with `src/eval/golden/*.html` + expected JSON | Field-level accuracy report (markdown) | local only, before merging LLM/prompt changes |
| Frontend unit | Vitest | Components, services | everywhere |
| E2E | Playwright | Login → create campaign → see leads → change status → export | CI (against compose `app` profile with fake LLM profile) |

Coverage gate: JaCoCo ≥ 70 % line coverage on `dev.leadlens.*` excluding `*Config`/DTOs. The build fails below that threshold from Phase 2 on.

## CI/CD (GitHub Actions, `.github/workflows/ci.yml`)
| Job | Trigger | Steps |
|---|---|---|
| `detect` | every run | finds out what the repository contains (today: whether `frontend/Dockerfile` exists) for the jobs below; `hashFiles()` is not allowed in a job-level `if:` |
| `backend` | PR + push main | JDK 25 setup, Gradle cache, `./gradlew check integrationTest jacocoTestReport` |
| `frontend` | PR + push main | Node 24, `npm ci`, lint, test, build |
| `frontend-react` | PR + push main | the React frontend on trial (ADR-0015): Node 24, `npm ci`, lint, test, build, and fails if `src/api/schema.d.ts` or the German translation is stale |
| `api-contract` | PR | exports OpenAPI and fails if `api/openapi.yaml` differs (forgotten regeneration) |
| `images` | push to `main` | build and push `leadlens-backend` (Boot buildpacks `bootBuildImage`, JRE 25) + `leadlens-frontend` (`frontend/Dockerfile`: Angular build served by nginx) and `leadlens-frontend-react` (`frontend-react/Dockerfile`, ADR-0015) to GHCR, tagged `sha` + `latest` |
| `e2e` | PR, nightly + manual (S3-07) | once per frontend (matrix `angular`, `react`; ADR-0015): builds both images in the job (not pushed), starts the compose `app` profile with `infra/docker-compose.e2e.yml` (fake LLM, no crawling or geocoding, a bcrypt hash of a per-run password), waits for the frontend's health check (nginx → backend), runs the Playwright flows in `e2e/`, the same specs for both frontends; on failure uploads the report and the container logs |

Release: tag `vX.Y.Z` on main at the end of each phase and write GitHub release notes from the commits.
Deploy to the PC: `docker compose --profile app pull && docker compose --profile app up -d`.

## Code style
- Java: Palantir Java Format via Spotless (`spotlessCheck` is part of `check`).
- TS/HTML/SCSS: Prettier + angular-eslint (`npm run lint`).
- SQL migrations: lowercase snake_case, `V{yyyyMMddHHmm}__{description}.sql` (timestamps avoid version clashes between branches).

## Documentation rules
- Every architectural decision gets an ADR in `docs/adr/` (template `0000-template.md`).
- Spring Modulith generates module diagrams into `backend/build/spring-modulith-docs`. Copy them to `docs/generated/` at each release.
- The README feature list is kept current. It is the portfolio front page.
