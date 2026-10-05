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
Every list pages through `app-pager` (S3-17, numbered pages in S3-21): how many rows match in total, which rows are
on screen, every page as a button, a box to jump to a page by number, and the page size. Long lists get the pager
above and below the table, so changing page needs no scrolling. The strip keeps the first and last page reachable and
draws a gap for the jumps in between (`pageSlots`). `ListPages` holds the page number, the page size and the total for
a list the backend pages; a list the page slices itself passes its own three numbers to the same component. Every status — of a lead, a campaign, a run or an import —
is shown by `app-status-chip`, which colours it by meaning: in progress, good, needs attention, failed, closed.

| Screen | Must have |
|---|---|
| Login | Username/password, error state |
| Dashboard | Campaign select with **All campaigns** first (the default, S3-16); 4 KPI tiles (leads total, new 7d, qualified, avg score), funnel by status, line chart new leads/day, table of last runs with status (with a campaign column while all are shown), and an "At work right now" card polling `/system/work` every 5 s: what the workers are doing, what is queued, and how many collected records are still waiting to become leads |
| Campaign wizard | 5 steps. Step 2 shows LLM suggestions as chips (approve/reject/add). Step 3 region: Bundesland select **or** map click + radius slider |
| Campaigns | Table with status chip, schedule, and per row: run now, schedule, run history, edit, archive (second click confirms). "Show archived" brings archived ones back into the list. The edit dialog is where a running campaign's **search parameters** are seen and changed: region, search terms, OSM tags, excluded words (typed freely, not only what the model suggested) and its categories (S3-17). Campaign types (S3-24, React frontend only for now): badges under the name, a "Filter by type" menu that narrows the list to the campaigns having every ticked type, and a picker in the wizard's first step and in the edit dialog that ticks existing types or adds one that is missing |
| Review | Two tabs with the open count: the categorisation queue as a table with an inline category picker and a search box, and the possible duplicates compared field by field, with the rows both companies agree on marked (S3-17) |
| Leads | Material table: name, category, city, score (badge + tooltip breakdown), signals icon, status. Filters: campaign, text, city, status, category (of that campaign), minimum score, "only with a signal" (S3-17), and when the lead was first seen — "any time", "on one day" or "between two days" (S3-20), the exact day being the same day at both ends so there is one code path and not two. Native `type="date"` inputs rather than a Material datepicker: the browser's own picker needs no date adapter and no locale parsing, and it hands over `yyyy-MM-dd`, which is what the API takes. A range that ends before it begins is refused in the panel, with the Apply button disabled, instead of being sent and answered with 400. Toggle to map (clustered markers coloured by score, a colour legend, and the company on hover) |
| Organization | Header with score and status dropdown. Tabs as listed above. Every field shows a small source icon (hover: source + date + evidence quote). "Similar companies" list. Corrections (S3-18): a pencil on the heading opens the company's fields, the contact list and the address list each add and remove entries, and an address without coordinates says that they are being looked up |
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
`start` (ng serve --proxy-config), `build`, `test` (vitest), `lint`, `gen:api` (openapi-generator-cli from `../api/openapi.yaml` into `src/app/api`).
The Playwright flows live in the top-level `e2e/` (`npm run e2e` there starts `ng serve` itself).

## The React frontend on trial (ADR-0015)
`frontend-react/` holds the same UI built with React 19, Vite, shadcn/ui (Radix + Tailwind) and TanStack Query. It is
a separate project that shares nothing with `frontend/` except `api/openapi.yaml`, runs on port 5173 against the same
backend, and passes the same Playwright flows (`E2E_FRONTEND=react npm run e2e` in `e2e/`). Everything on this page
describes what both do; `frontend-react/README.md` says how the React one is organised and what each Angular
concept became. One of the two is deleted before feature work continues, and this page is then rewritten for the
one that stays.
