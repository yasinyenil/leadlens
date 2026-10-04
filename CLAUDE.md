# CLAUDE.md — instructions for Claude Code

You are working on **LeadLens**, a keyword-driven B2B lead intelligence platform.
Backend: Java 25 / Spring Boot 4.1 / Spring Modulith / Spring AI 2.0 (Ollama).
Frontend: Angular 22. DB: PostgreSQL 17 + PostGIS + pgvector. Jobs: JobRunr.

The owner is an experienced .NET developer **learning Java**. When you introduce a
Java/Spring concept for the first time in a PR, add one short comment or PR note
explaining the .NET equivalent (e.g. "`@Transactional` ≈ `TransactionScope`").

## Read before coding
1. `docs/13-roadmap-backlog.md` — find the story you were asked to implement (IDs like `S1-04`).
2. `docs/02-architecture.md` — module boundaries (enforced by Spring Modulith tests).
3. `docs/07-data-model.md` — schema; every schema change is a new Flyway migration.
4. The relevant ADRs in `docs/adr/`. Do not contradict an ADR; if a change requires it,
   write a new ADR with status `Proposed` and stop for review.

## Repository layout
```
backend/   Spring Boot app (Gradle Kotlin DSL, single Gradle module, Modulith modules as packages)
frontend/  Angular 22 workspace (standalone components, signals, zoneless)
frontend-react/  the same UI in React 19 + shadcn/ui, on trial next to Angular (ADR-0015); see its README
e2e/       Playwright flows, run against either frontend (`E2E_FRONTEND=angular|react`)
infra/     docker-compose.yml, Postgres image, observability config
docs/      All documentation + ADRs
api/       openapi.yaml — generated from backend, committed; frontend client is generated from it
prompts/   Reusable prompts for Claude Code sessions
```

## Commands
| Task | Command |
|---|---|
| Backend unit tests (always run) | `cd backend && ./gradlew test` |
| Backend integration tests (needs Docker) | `cd backend && ./gradlew integrationTest` |
| Format Java | `cd backend && ./gradlew spotlessApply` |
| Full backend check | `cd backend && ./gradlew check` |
| Export OpenAPI spec | `cd backend && ./gradlew exportOpenApi` → writes `api/openapi.yaml` |
| Frontend install | `cd frontend && npm ci` |
| Frontend lint / test / build | `npm run lint` · `npm test -- --watch=false` · `npm run build` |
| Regenerate API client | `cd frontend && npm run gen:api` |
| React frontend (ADR-0015) | `cd frontend-react && npm ci` · `npm start` (port 5173) · `npm run lint` · `npm test -- --watch=false` · `npm run build` · `npm run gen:api` · `npm run i18n:check` |
| End-to-end tests | `cd e2e && npm ci && npm run e2e` (`E2E_FRONTEND=react` for the React frontend) |
| Local infra | `docker compose -f infra/docker-compose.yml up -d` |

If Docker is not available in your environment (e.g. Claude Code on the web), run only unit tests
and say so in the PR description; CI runs the integration tests.
**Ollama is never available in CI or in cloud sessions.** All LLM-dependent code must be testable
with the `FakeChatModel` / `FakeEmbeddingModel` doubles in
`backend/src/main/java/dev/leadlens/extraction/internal/llm/fake/`. They live in `src/main` on purpose: the
`LEADLENS_LLM_PROFILE=fake` profile is used by the containerised app for e2e (docs 04/06), where test
classes are not on the classpath. Activate them with `LEADLENS_LLM_PROFILE=fake`.

## Coding rules — backend
- Package root: `dev.leadlens`. Modules: `campaign`, `collection`, `extraction`, `organization`,
  `scoring`, `lead`, `compliance`, `shared`. A module may only use another module's **top-level
  package** (its API) or a package published with `@NamedInterface` (e.g. `extraction.llm`);
  `internal` sub-packages are private. `shared` is an open module, so all of it may be used.
  `extraction` is a leaf: it depends only on `shared` and takes everything else as arguments (ADR-0012).
  `ModularityTests` must pass.
- Cross-module side effects go through **Spring application events** (`@ApplicationModuleListener`),
  not direct service calls, when the caller does not need the result.
- Use Java `record`s for DTOs, commands and events. Entities are JPA classes in `internal`.
- Constructor injection only. No field `@Autowired`. No Lombok.
- `@Transactional` only on application services, never on controllers or repositories.
- REST: `/api/v1/...`, RFC 9457 `ProblemDetail` for errors, `?page=&limit=` pagination returning
  `{items, page, pageSize, total, totalPages}` for lists (S3-21; it was a cursor until the UI needed page numbers).
- Every outbound HTTP call goes through `shared.http.PoliteHttpClient` (rate limit, robots.txt for crawled sites, UA).
- Every LLM call goes through `extraction.llm.LlmGateway` (logging to `llm_call`, timeouts, schema validation).
- Never log personal data (names, emails, phones) at INFO or above.
- Tests: JUnit Jupiter + AssertJ. Name tests `method_condition_expectedResult`.
  Unit tests: `*Test.java`. Integration tests (Testcontainers): `*IT.java`, tagged `integration`.

## Coding rules — frontend
These are the rules of `frontend/` (Angular). While the React frontend is on trial (ADR-0015) a UI change is made in
both, `frontend-react/README.md` holds the React counterparts of these rules, and the flows in `e2e/` must pass
against both. Do not share source between the two: the loser is deleted as a folder.
- Standalone components, `ChangeDetectionStrategy.OnPush`, signals for state, `inject()` for DI.
- Feature folders under `src/app/features/<feature>`; shared UI in `src/app/shared/ui`.
- Only call the backend through the generated client in `src/app/api` (never hand-write HTTP URLs).
- Angular Material for components; no other UI kit.
- Typed reactive forms. Tests with Vitest + Angular Testing Library style (query by role/label).
- Every UI text is translatable (S3-11): `i18n` in templates, `$localize` in code. After adding or changing text run
  `npm run i18n:extract`, translate the new ids in `public/i18n/de.json`, and `npm run i18n:check`.

## Hard "do not" list (legal and product constraints)
- Do NOT implement scraping of LinkedIn, Xing, Indeed, Google Maps/Search, or any site whose ToS forbids it.
- Do NOT implement bulk email sending. The product researches; humans contact.
- Do NOT bypass robots.txt, CAPTCHAs, logins or rate limits. robots.txt governs *crawling*; the documented APIs
  listed in `leadlens.http.api-hosts` are governed by their operators' usage policies instead (ADR-0014). Never add a
  crawled website to that list.
- Do NOT store Google Places content other than `place_id` (see ADR-0008).
- Do NOT store private (non-business) data about persons: only name, business role, organization, source.
- Do NOT add a cloud LLM dependency. LLM = local Ollama only (ADR-0004).
- Do NOT add new infrastructure (Kafka, Redis, Elasticsearch, …) without an ADR.

## Definition of Done (check before you finish)
- [ ] Story acceptance criteria in `docs/13-roadmap-backlog.md` are met; tick them in the doc
- [ ] Unit tests for new logic; integration test for new repository queries / migrations
- [ ] `./gradlew check` and `npm run lint && npm test` pass (or explain what could not run)
- [ ] OpenAPI exported and the frontend clients regenerated (`frontend` and `frontend-react`) if the API changed
- [ ] Docs updated (data model, API, ADR) if behaviour or schema changed
- [ ] Conventional Commit message, e.g. `feat(collection): add Overpass connector (S1-04)`

## Workflow for a story
1. Restate the story and acceptance criteria, list files you will touch, then implement.
2. Keep PRs small (one story). Branch name: `feat/S1-04-overpass-connector`.
3. Finish with a PR description using `.github/pull_request_template.md`.
