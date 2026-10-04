# ADR-0015: A second, React frontend next to the Angular one, for a time-boxed comparison
- Status: Accepted · Date: 2026-10-04 · Accepted by the owner 2026-10-04, with shadcn/ui as the component library
  and all three phases to be built

## Context
ADR-0005 chose Angular 22 with Angular Material. The owner wants to build the same UI in React, compare the two on
this real application, and then continue with one of them. Both must work against the same backend until that
choice is made. No new feature work starts before one of the two is removed.

Two shapes were on the table: one application that can be switched between Angular and React, or two separate
projects.

What already makes a second frontend cheap:

- The backend knows nothing about the UI. The contract is `api/openapi.yaml` (ADR-0011) and each frontend
  generates its own client from it.
- The frontend image is nginx serving static files and proxying `/api` to the backend (S3-07), so the SPA and the API
  share one origin and the session cookie and XSRF work without CORS (ADR-0009). Any static build fits that image.
- The Playwright suite in `frontend/e2e` talks to the app through roles and labels, not through Angular internals.

## Decision
Add the React app as a **separate sibling project**, `frontend-react/`, and leave `frontend/` untouched.

- **Nothing is shared at source level** between the two except `api/openapi.yaml`. No shared component library, no
  workspace, no monorepo tool. Each project has its own `package.json`, lock file, lint, tests and Dockerfile.
- **The switch is at deployment, not inside an app.** `frontend-react/` builds a second image,
  `leadlens-frontend-react`, with the same nginx template. `infra/docker-compose.yml` picks one of the two images
  with a variable (`LEADLENS_FRONTEND_IMAGE`, default `leadlens-frontend`). In development the two dev servers run
  side by side on different ports (4200 and 5173), both proxying `/api` to the same backend.
- **The e2e suite moves to a top-level `e2e/`** and takes the base URL from the environment, so the same specs run
  against either frontend. It is the definition of "the React app does the same thing", and it survives whichever
  project is deleted.
- **CI gets a second frontend job** for `frontend-react/` (lint, test, build), and the e2e job runs as a matrix over
  both images.
- **React stack**: React 19 + TypeScript + Vite, **shadcn/ui** (Radix primitives + Tailwind CSS; the owner's
  choice over MUI, so the two frontends also differ in look), React Router, TanStack Query for server state,
  Leaflet used directly as the Angular app does, the daily chart as plain SVG as the Angular app does,
  Vitest + Testing Library, a typed client generated from `api/openapi.yaml` (`openapi-typescript` +
  `openapi-fetch`), and a `de.json` translation file checked in CI like the Angular one. Forms are controlled
  components; none of them is large enough to need a form library.
- **The trial ends with an ADR.** It either supersedes ADR-0005 (React stays, `frontend/` is deleted and
  `frontend-react/` is renamed to `frontend/`) or confirms it (`frontend-react/` is deleted). CLAUDE.md's frontend
  rules are rewritten at that point, not before; until then they apply to `frontend/` only.

## Alternatives considered
**One application with a runtime switch** (a shell that mounts Angular or React, micro-frontends, module
federation, or React components wrapped as custom elements inside Angular). Rejected. The switch itself becomes the
most complicated code in the frontend, both frameworks ship in one bundle, routing, auth state and theming have to
be bridged between them, and neither side is then a fair example of its framework. Worst, removing the loser means
untangling it instead of deleting a folder.

**A monorepo workspace (Nx / npm workspaces) with shared UI-agnostic code.** Rejected for a trial. The shareable
code is small (a few pure functions such as the schedule and marker-style logic), and a shared package ties the two
projects together exactly where we want a clean cut later.

**A long-lived git branch for React.** Rejected. The two cannot run side by side, the e2e suite cannot be run
against both in one CI run, and the branch drifts from `main`.

**Port only a slice and decide from that.** Not rejected, see Consequences: it is the recommended first phase.

## Consequences
- Removing either frontend is deleting one directory, one CI job and one compose option.
- Until the decision, every UI change costs twice. That is acceptable only because feature work is frozen for the
  duration; the trial should be short.
- The backend, `api/openapi.yaml`, the nginx template and the security model (session cookie + XSRF, ADR-0009) do
  not change.
- The full UI is about 14 screens and dialogs. The port is done in phases so the comparison can stop early:
  1. Skeleton: project, generated client, auth (login, guard, 401 handling), shell, i18n, Docker image, CI job,
     top-level `e2e/` running against both.
  2. A representative slice: leads list (table, filters, paging), organization detail with the lead panel, the map,
     and the campaign wizard. These cover tables, forms, dialogs and Leaflet, which is where the frameworks differ.
  3. The rest (dashboard, review, imports, settings, subject requests) only if the choice is still open after 2.
- "Which is stronger" will not be settled by capability: both can build this app. The trial measures what matters
  here: lines of code and test code for the same screen, bundle size, build and test time, how the generated client
  and forms feel, and which one the owner is faster in. ADR-0005's CV argument for Angular still stands and belongs
  in the final decision.
