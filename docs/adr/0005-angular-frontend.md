# ADR-0005: Angular 22 SPA with Angular Material
- Status: Accepted · Date: 2026-09-22
## Context
The owner knows React/Next/Vue. Angular + Spring Boot is the most common enterprise pairing in Germany, which gives the CV value. The app is an internal data-heavy UI (tables, forms, map).
## Decision
Use Angular 22 (standalone, zoneless, signals) with Angular Material, Leaflet and ECharts, served by nginx in the containerised setup. SSR is not needed (internal app, no SEO).
## Alternatives considered
React/Next.js (already on the CV), Vaadin (Java-only UI, less transferable).
## Consequences
There is a learning curve, but it is aligned with the career goal. The generated OpenAPI client keeps the frontend type-safe.
