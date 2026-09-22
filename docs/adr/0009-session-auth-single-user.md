# ADR-0009: Session-based single-user auth, same-origin SPA
- Status: Accepted · Date: 2026-09-22
## Decision
Spring Security form/JSON login with one admin user (bcrypt hash from env), `JSESSIONID` HttpOnly cookie, `CookieCsrfTokenRepository` + Angular's built-in XSRF support. The SPA and the API are served same-origin (dev proxy / nginx), so no CORS and no JWT are needed.
## Alternatives considered
JWT in localStorage (XSS exposure, token refresh complexity), Keycloak (valuable later for multi-user, see icebox).
## Consequences
Simple and secure for a local app. Exposing the app to the internet requires revisiting this ADR (TLS, VPN, MFA).
