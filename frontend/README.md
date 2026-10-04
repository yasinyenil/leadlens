# frontend

Angular 22 SPA (created by story **S0-03**): standalone components, zoneless, signals, Angular Material M3.
Structure and screens: `docs/11-frontend.md`.

## Requirements
Node **24 LTS** (Angular 22 needs `^22.22.3 || ^24.15.0 || >=26`). `npm run gen:api` additionally needs a JDK,
because openapi-generator is a Java tool (docs/05 installs Temurin 25).

## Commands
| Task | Command |
|---|---|
| Install | `npm ci` |
| Dev server (proxies `/api` and `/actuator` to :8080) | `npm start` → http://localhost:4200 |
| Unit tests (Vitest) | `npm test -- --watch=false` |
| Lint | `npm run lint` |
| Format / check | `npm run format` · `npm run format:check` |
| Production build | `npm run build` |
| E2E (Playwright, starts `ng serve` itself) | `npm run e2e` in `../e2e` (shared with the React frontend, ADR-0015) |
| Regenerate the API client from `api/openapi.yaml` | `npm run gen:api` |

## Layout
```
src/app/
  api/        generated from api/openapi.yaml (ADR-0011) — do not edit, excluded from lint and Prettier
  core/       guards, interceptors, layout (filled from S0-05 on)
  shared/ui/  reusable presentational components
  features/   dashboard, campaigns, leads, review, settings — lazy-loaded routes
  app.ts      the shell: toolbar, side nav, attribution footer
```

## Conventions
- Standalone components, `ChangeDetectionStrategy.OnPush`, signals for state, `inject()` for DI.
- Backend calls only through the generated client in `src/app/api`, never hand-written URLs.
- Angular Material only, M3 theme. `color-scheme: light dark` follows the operating system setting.
- Tests query by role or label (`@testing-library/angular`), not by CSS selector.
- Session cookie auth with XSRF (ADR-0009) is configured in `app.config.ts`; same-origin through the proxy, so no CORS.
