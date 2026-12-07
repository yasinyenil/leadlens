# 04 — Infrastructure

## Target machine (the owner's PC)
| Component | Value | Consequence |
|---|---|---|
| CPU | Intel Core 9th gen (UHD 630 iGPU) | Fine for Java, Postgres, crawling |
| GPU | **NVIDIA GTX 1650, 4 GB VRAM** (Turing, CUDA ok) | One small model loaded at a time. Profile `small` |
| RAM | 16 GB minimum, 32 GB recommended | Budget below |
| Disk | SSD, ≥ 50 GB free | Models ~4 GB, DB grows ~1–5 GB/year, raw HTML is pruned after 90 days |
| OS | Windows 11 + WSL2 + Docker Desktop | Ollama native on Windows |

### RAM budget (16 GB machine)
| Process | Limit |
|---|---|
| Windows + browser + IDE | ~7 GB |
| Docker/WSL2 VM (`.wslconfig memory=6GB`) | 6 GB |
| └ Postgres | 1.5 GB (`shared_buffers=512MB`) |
| └ Backend JVM (when containerised) | 1.5 GB (`-XX:MaxRAMPercentage=75` on a 2 GB container) |
| └ Prometheus + Grafana (optional profile) | 0.7 GB |
| Ollama (system RAM for offloaded layers + runtime) | ~2 GB |

## LLM profiles
Configured by `LEADLENS_LLM_PROFILE`. Model names are pinned in `application.yml` and can be changed without code changes.

| Profile | Hardware | Chat / extraction model | Embedding model | Expected throughput* |
|---|---|---|---|---|
| `tiny` | CPU only | `qwen3.5:0.8b` (1.0 GB) | `nomic-embed-text` | ~40–60 docs/h |
| **`small` (default)** | **GTX 1650 4 GB** | **`qwen3.5:2b-q4_K_M`** (1.9 GB) | **`nomic-embed-text`** (768 dims, 323 MB) | **~150–250 docs/h** |
| `medium` | 8–12 GB VRAM, or 4 GB with CPU offload | `qwen3.5:4b` (3.7 GB) | `nomic-embed-text` | ~300–500 docs/h |
| `large` | 16 GB+ VRAM | `qwen3.5:9b` | `nomic-embed-text` | ~400–700 docs/h, best quality |

**Measured on the GTX 1650 (S0-07, ADR-0013):** `qwen3.5:2b-q4_K_M` (1.7 GB resident at 8192 context) and
`nomic-embed-text` run at 100 % GPU. `qwen3.5:4b`
(3.7 GB) does **not** fit and is split ~45 % CPU / 55 % GPU at both 4096 and 8192 context, which roughly halves
throughput. The throughput column is still an estimate from the old model line; S1-08 re-measures it with
`extractionEval`.
| `fake` | CI / e2e / cloud sessions | `FakeChatModel` (canned JSON) | `FakeEmbeddingModel` (deterministic hash vectors) | instant, no Ollama needed |

\*Doc = one cleaned page of ≤ 1,500 tokens in and ≤ 400 tokens out, at temperature 0. With the rules-first strategy (09), only ~40 % of documents need an LLM call at all.
The embedding dimension (768) is fixed in the schema. Changing the embedding model means a migration plus a re-embed job.

Ollama settings on Windows (System → Environment variables):
```
OLLAMA_MAX_LOADED_MODELS=1
OLLAMA_NUM_PARALLEL=1
OLLAMA_KEEP_ALIVE=10m
OLLAMA_CONTEXT_LENGTH=8192
```
Qwen3 "thinking" mode is disabled for extraction (Ollama `think=false`) to save tokens. Extraction does not need reasoning traces.

## Containers (`infra/docker-compose.yml`)
| Service | Image | Port (host) | Profile | Volume |
|---|---|---|---|---|
| `postgres` | `leadlens/postgres:17` (built from `infra/postgres`) | 127.0.0.1:5432 | default | `pgdata` |
| `backup` | same image, runs `pg_dump` daily at 02:30, keeps 7 dumps | — | default | `./backups` |
| `backend` | `ghcr.io/<owner>/leadlens-backend:${LEADLENS_IMAGE_TAG}` | 127.0.0.1:8080, 127.0.0.1:8000 (JobRunr, off in the container) | `app` | — |
| `frontend` | `ghcr.io/<owner>/leadlens-frontend`: the Angular build on nginx (`frontend/Dockerfile`, `frontend/nginx/default.conf.template`); proxies `/api` and `/actuator/health` to `LEADLENS_BACKEND` (default `http://backend:8080`); healthy once the backend answers through it | 80 | `app` | — |
| `prometheus` | `prom/prometheus`, scrapes `/actuator/prometheus` with `LEADLENS_METRICS_TOKEN` from `.env` | 127.0.0.1:9090 | `observability` | `promdata` |
| `grafana` | `grafana/grafana`, data source and the LeadLens dashboard provisioned from `infra/observability/grafana`; refuses to start without `GRAFANA_ADMIN_PASSWORD` | 127.0.0.1:3000 | `observability` | `grafanadata` |

Day-to-day development: only the default profile runs in Docker. The backend runs from IntelliJ and the frontend from `ng serve`, which gives fast reload and debugging.
Full-stack demo: `docker compose --profile app --profile observability up -d`.

Images (S3-07): `cd backend && ./gradlew bootBuildImage` (Paketo buildpacks, JRE 25, no Dockerfile) and
`docker build -t leadlens-frontend frontend`. CI pushes both to GHCR from `main`. While the React frontend is on
trial (ADR-0015) there is a second one, `docker build -t leadlens-frontend-react frontend-react`, and compose serves
it instead when `LEADLENS_FRONTEND_IMAGE=leadlens-frontend-react` is set. End-to-end tests run against the
same images: `docker compose -f infra/docker-compose.yml -f infra/docker-compose.e2e.yml --profile app up -d --wait`
with `E2E_ADMIN_PASSWORD_HASH` set to the bcrypt hash of a password, then `E2E_BASE_URL=http://localhost
E2E_PASSWORD=<it> npm run e2e` in `e2e`. The e2e override uses the fake LLM and switches crawling and geocoding
off, so the flows need no network and no Ollama.

Metrics (S3-06): set `LEADLENS_METRICS_TOKEN` in `.env` (e.g. `openssl rand -hex 32`); the backend accepts it as a
bearer token on `/actuator/prometheus`, and the Prometheus service writes it to the file its scrape config reads. With
the backend in the IDE, `docker compose -f infra/docker-compose.yml --profile observability up -d` is enough:
Prometheus scrapes `host.docker.internal:8080` (and `backend:8080` when the app profile runs). Grafana at http://localhost:3000 (admin / `GRAFANA_ADMIN_PASSWORD`)
opens with the *LeadLens* dashboard: documents per source, leads per campaign and status, LLM latency and failures,
outbound HTTP per host with retries and robots.txt blocks, jobs by state, retention, API errors, JVM heap. Edit it in
`infra/observability/grafana/dashboards/leadlens.json`; the UI copy is read-only.

## Port map
| Port | What |
|---|---|
| 4200 | Angular dev server (proxies `/api` → 8080) |
| 8080 | Backend API, Swagger UI at `/swagger-ui.html`, Actuator at `/actuator` |
| 8000 | JobRunr dashboard |
| 5432 | PostgreSQL |
| 11434 | Ollama (native) |
| 9090 / 3000 | Prometheus / Grafana |
| 80 | nginx (app profile), the only port compose publishes to the network |

Everything but :80 is bound to `127.0.0.1` (`LEADLENS_BIND_ADDRESS`). Docker writes its own iptables rules, so a port
published on `0.0.0.0` is open to the network even when ufw/firewalld says otherwise. From another machine use an SSH
tunnel: `ssh -L 8000:127.0.0.1:8000 <server>`.

## Security baseline
What protects the app when it runs anywhere but on the owner's PC. The response to a leaked secret is in
[docs/runbooks/secret-leak-response.md](runbooks/secret-leak-response.md).

| Concern | Measure | Where |
|---|---|---|
| Admin login brute force | lockout after 5 failures per client address / 20 per user name for 15 min (429 + `Retry-After`); nginx limits the endpoint to 5/min per address | `LoginAttemptLimiter`, `leadlens.login.*`, nginx `limit_req` |
| Generated password in logs | the docker profile refuses to start without `LEADLENS_ADMIN_PASSWORD_HASH`; a malformed hash fails at startup instead of locking the operator out | `SecurityConfiguration` |
| Session cookie | `HttpOnly`, `SameSite=Strict`, `Secure` with `LEADLENS_SECURE_COOKIES=true` behind HTTPS, 8 h timeout | `server.servlet.session` |
| Browser hardening | CSP without inline scripts, `X-Frame-Options`, `nosniff`, `Referrer-Policy`, `Permissions-Policy`, COOP; HSTS when the request came over HTTPS | `nginx/security-headers.conf` (both frontends) |
| SSRF from crawled URLs | every request and every redirect hop is resolved and refused unless all addresses are public unicast; http(s) only; at most 5 redirects, no https→http | `AddressGuard`, `PoliteHttpClient` |
| JobRunr dashboard | no login of its own: off in the container, password via `LEADLENS_JOBRUNR_DASHBOARD_PASSWORD`, port on 127.0.0.1 | `jobrunr.dashboard.*` |
| Grafana | no `admin` fallback, sign-up and anonymous access off | compose |
| Supply chain | images only from the owner's namespace (`GITHUB_OWNER`), pinnable per commit (`LEADLENS_IMAGE_TAG`); Prometheus/Grafana pinned; Actions pinned to SHAs; CI token read-only except the image push job; Dependabot for every npm folder, Dockerfiles and compose | compose, `.github/` |

TLS: nginx listens on :80 only. For a server, put a TLS proxy in front (Caddy or the host's nginx) that sets
`X-Forwarded-Proto: https`, then set `LEADLENS_SECURE_COOKIES=true`; nginx adds HSTS for such requests.

## Backup & restore
- `backup` service: `pg_dump -Fc` daily at 02:30 into `infra/backups/leadlens-YYYYMMDD-HHMMSS.dump`, retaining 7 days.
  On demand: `docker compose -f infra/docker-compose.yml run --rm --entrypoint /bin/sh backup /backup.sh once`.
- Weekly: the owner copies the newest dump to external storage/cloud drive (manual).
- Restore: `docker compose exec -T postgres pg_restore -U leadlens -d leadlens --clean --if-exists < infra/backups/<file>.dump`.
- Full procedure, including the verified restore test: [docs/runbooks/backup-restore.md](runbooks/backup-restore.md).

## Environments
| Env | Where | Data | Purpose |
|---|---|---|---|
| `dev` | PC (IDE + compose) | real | daily work |
| `test` | Testcontainers in JUnit / CI | synthetic fixtures | automated tests |
| `ci` | GitHub Actions ubuntu-latest | synthetic | build, test, images |
| `docker` | PC, compose `app` profile | real | demo / "production" on the PC |

There is no public deployment in v1. If the app is ever exposed, the requirements are: a reverse proxy with TLS (Caddy), a VPN (Tailscale) instead of open ports, and the ADR-0009 auth being revisited.
