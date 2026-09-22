# ADR-0011: Code-first OpenAPI, committed contract, generated Angular client
- Status: Accepted · Date: 2026-09-22
## Decision
springdoc generates the spec from controllers. `./gradlew exportOpenApi` writes `api/openapi.yaml` (committed). The frontend generates its client with `openapi-generator` (`typescript-angular`). CI fails if the committed spec is stale.
## Consequences
Type safety end-to-end, and API changes are visible in PR diffs.
