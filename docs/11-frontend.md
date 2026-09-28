# 11 — Frontend (Angular 22)

## Principles
Standalone components · zoneless change detection · signals (`signal`, `computed`, `resource`/`httpResource` for reads) ·
`OnPush` everywhere · typed reactive forms · generated API client only · Angular Material (M3 theme, light/dark) · lazy-loaded feature routes.
State: a small signal-based store service per feature (`LeadsStore`) instead of NgRx (ADR-0006).

## Structure
```
frontend/src/app/
  api/                      # generated (openapi-generator typescript-angular) — do not edit
  core/                     # auth guard, http interceptors (error → snackbar), layout shell
  shared/ui/                # score-badge, status-chip, empty-state, confirm-dialog, map (Leaflet wrapper)
  features/
    dashboard/              # KPIs, leads per status (funnel), new leads per day, source health
    campaigns/              # list, create/edit wizard (keyword → approve expansion → region → sources → taxonomy → schedule)
    leads/                  # table (sort/filter/paginate), map view toggle, bulk status, CSV export
    organization/           # profile: overview, locations map, persons, contacts, signals timeline, provenance, activity
    review/                 # merge candidates, unclassified orgs
    imports/                # CSV upload + column mapping
    settings/               # suppressions, subject requests, LLM status
  app.routes.ts, app.config.ts
```

## Screens and key interactions
| Screen | Must have |
|---|---|
| Login | Username/password, error state |
| Dashboard | Campaign select with **All campaigns** first (the default, S3-16); 4 KPI tiles (leads total, new 7d, qualified, avg score), funnel by status, line chart new leads/day, table of last runs with status (with a campaign column while all are shown), and an "At work right now" card polling `/system/work` every 5 s: what the workers are doing, what is queued, and how many collected records are still waiting to become leads |
| Campaign wizard | 5 steps. Step 2 shows LLM suggestions as chips (approve/reject/add). Step 3 region: Bundesland select **or** map click + radius slider |
| Leads | Material table: name, category, city, score (badge + tooltip breakdown), signals icon, status. Filters in a side panel. Toggle to map (clustered markers coloured by score) |
| Organization | Header with score and status dropdown. Tabs as listed above. Every field shows a small source icon (hover: source + date + evidence quote). "Similar companies" list |
| Review | Side-by-side comparison of two orgs with the match reasons, buttons Merge / Keep apart |
| Settings | Suppression list CRUD (S3-03), subject requests (S3-05: find by name and optional email, download the answer as JSON, delete per company or by email with a second click), LLM health card |

Fonts: Roboto and Material Symbols are self-hosted from npm (`@fontsource/roboto`, `material-symbols`), never loaded
from Google's CDN (S3-12, GDPR); `mat-icon` uses the `material-symbols-outlined` class, set in `app.config.ts`.
Footer: OSM/BA attribution. UI language: German or English (S3-11). Every text is marked (`i18n` in templates,
`$localize` in code); `src/main.ts` loads `public/i18n/de.json` at runtime before the app starts, so one build serves
both languages. The browser's language decides unless the operator picked one in the toolbar's language menu
(stored per browser); dates follow the locale. Workflow for new text: `npm run i18n:extract` (writes
`src/locale/messages.json`), translate the new ids in `public/i18n/de.json`, `npm run i18n:check`; CI fails when
either file is stale. Messages from the backend (ProblemDetail texts) stay English.

## Dev proxy
`proxy.conf.json`: `/api` → `http://localhost:8080` (secure false, changeOrigin true). In production nginx does the same, so everything stays same-origin and cookies + XSRF work without CORS.

## Scripts (`package.json`)
`start` (ng serve --proxy-config), `build`, `test` (vitest), `lint`, `e2e` (playwright), `gen:api` (openapi-generator-cli from `../api/openapi.yaml` into `src/app/api`).
