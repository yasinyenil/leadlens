# ADR-0006: Signal-based feature stores instead of NgRx
- Status: Accepted · Date: 2026-09-22
## Decision
Each feature has an `@Injectable` store built on `signal`/`computed` and `httpResource`. No NgRx.
## Consequences
Less boilerplate. If cross-feature state grows, reconsider `@ngrx/signals`.
