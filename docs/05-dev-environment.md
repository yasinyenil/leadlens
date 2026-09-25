# 05 — Development Environment

## 1. One-time setup on Windows 11
Run these in PowerShell (Admin). `winget` ships with Windows 11.

```powershell
wsl --install                                    # reboot afterwards
winget install -e --id Docker.DockerDesktop     # enable "Use WSL2 based engine"
winget install -e --id Git.Git
winget install -e --id EclipseAdoptium.Temurin.25.JDK
winget install -e --id OpenJS.NodeJS.LTS         # Node 24 LTS
winget install -e --id Ollama.Ollama
winget install -e --id JetBrains.IntelliJIDEA.Community
winget install -e --id Microsoft.VisualStudioCode
winget install -e --id GitHub.cli
```
Verify with `java -version` (25), `node -v` (v24), `docker version`, `ollama --version`, and `nvidia-smi` (should show the GTX 1650).

Limit the WSL2 memory in `%UserProfile%\.wslconfig`:
```ini
[wsl2]
memory=6GB
processors=4
```

Set the Ollama environment variables from [04](04-infrastructure.md#llm-profiles), restart Ollama, then:
```powershell
ollama pull qwen3.5:2b-q4_K_M
ollama pull nomic-embed-text
ollama run qwen3.5:2b-q4_K_M "Say hi in German"   # smoke test, check that nvidia-smi shows VRAM in use
```

## 2. Where the code lives
Clone the repository **inside the Windows filesystem** (e.g. `C:\dev\leadlens`) if you use IntelliJ on Windows.
The Gradle wrapper and npm both work there. Docker volumes are managed by Docker Desktop, so the WSL filesystem is not required.

## 3. IDEs
**IntelliJ IDEA (backend).** Open `backend/`. Install the plugins: *Spring Boot Assistant* (Community edition) or use Ultimate's built-in Spring support, and *Palantir Java Format*.
Run config: `LeadLensApplication` with profile `dev`, env file `.env` (EnvFile plugin) or env vars.
Set Settings → Build → Gradle → *Build and run using: Gradle*. Set the JDK to Temurin 25.

**VS Code (frontend).** Open `frontend/`. Recommended extensions (`.vscode/extensions.json`): Angular Language Service, ESLint, Prettier, Vitest.

## 4. Daily loop
One command starts everything (Postgres, backend, frontend) and **Ctrl+C stops everything**:
```bash
./scripts/dev.sh start
```
It prints the URLs and, while `LEADLENS_ADMIN_PASSWORD_HASH` is empty, the generated admin password.
The backend runs natively when a JDK 25+ is on the PATH, otherwise inside `gradle:9.7.1-jdk25` (slower, but no
JDK needed). If a terminal is closed without Ctrl+C, `./scripts/dev.sh stop` cleans up the leftovers;
`status` and `logs` are also available.

On Windows run it as `.\scripts\dev.cmd start` from PowerShell or cmd. Typing `dev.sh start` there opens the
file in an editor instead of running it, because Windows resolves `.sh` through the shell association;
`dev.cmd` hands it to Git Bash. Git Bash itself takes `./scripts/dev.sh start` directly.

### A login that survives a restart

While `LEADLENS_ADMIN_PASSWORD_HASH` is empty the app generates a password at every startup and logs it, which
means the login changes every time you restart. To fix one, put a bcrypt hash of your own password in `.env`:

```bash
docker run --rm httpd:alpine htpasswd -bnBC 12 "" 'your-password' | tr -d ':\n'
```

Copy the output (it starts with `$2y$`) into `LEADLENS_ADMIN_PASSWORD_HASH` in the repo-root `.env`, and note
that the command puts the password in your shell history. The username comes from `LEADLENS_ADMIN_USER`
(default `admin`). Only the hash is ever stored, and `.env` is git-ignored (ADR-0009).

### Regenerating the API client

`api/openapi.yaml` is exported from the backend and the TypeScript client is generated from it (ADR-0011):
```bash
cd backend && ./gradlew exportOpenApi
cd frontend && npm run gen:api
```
`npm run gen:api` shells out to `java`, because openapi-generator is a Java tool. Without a JDK on the PATH it
fails with `java is not recognized`; run the committed generator jar in the same container the backend uses:
```bash
docker run --rm -v "$PWD:/work" -w /work/frontend gradle:9.7.1-jdk25 \
  java -jar node_modules/@openapitools/openapi-generator-cli/versions/7.25.0.jar \
  generate -i ../api/openapi.yaml -g typescript-angular -o src/app/api \
  --additional-properties=providedIn=root,withInterfaces=true,fileNaming=kebab-case
```
A new endpoint should carry an explicit `operationId`, otherwise springdoc names it after the Java method and
appends a number when two controllers both have a `list`, which the client then inherits as `list1`.

Starting the parts by hand instead:
```bash
docker compose -f infra/docker-compose.yml up -d        # postgres + backup
cd backend && ./gradlew bootRun --args='--spring.profiles.active=dev'
cd frontend && npm start                                # http://localhost:4200
```
| URL | What |
|---|---|
| http://localhost:4200 | App |
| http://localhost:8080/swagger-ui.html | API explorer |
| http://localhost:8000 | JobRunr dashboard (jobs, retries) |
| http://localhost:8080/actuator/health | Health |

DB client: IntelliJ Database tool window or DBeaver (`winget install dbeaver.dbeaver`), connecting to `localhost:5432` with the credentials from `.env`.

## 5. Claude Code setup (GitHub repo workflow)
1. Create an empty GitHub repo `leadlens` (public is best for the portfolio). Push this starter pack:
   ```bash
   git init -b main && git add . && git commit -m "docs: project foundation" 
   gh repo create leadlens --public --source=. --push
   ```
2. Open Claude Code (claude.ai/code or the desktop app) and select the repo.
3. **Environment for cloud sessions.** Claude Code on the web runs in a cloud sandbox. It has no GPU, no Ollama and possibly no Docker.
   That is why:
   - the setup script `scripts/claude-setup.sh` installs JDK 25 if it is missing (the Gradle wrapper handles Gradle and npm handles Node packages),
   - network access must allow Maven Central, Gradle plugin portal and the npm registry (the default "trusted" network setting covers package registries),
   - LLM code is tested with fakes and integration tests run in GitHub Actions (see CLAUDE.md).
4. Use one session per story. Kick off with the prompt in `prompts/implement-story.md`, e.g. *"Implement S0-02"*.
5. Review the PR on GitHub. CI must be green. Squash-merge. Pull locally and run against real Ollama for LLM stories (S1-06+).
   For those stories, also run `./gradlew extractionEval` locally (it needs Ollama) and paste the score into the PR.

Local Claude Code (desktop app, local folder) is also fine. It can reach Docker and Ollama on the PC, so it can run integration tests and the extraction eval itself.

## 6. Troubleshooting
| Symptom | Fix |
|---|---|
| Ollama uses CPU (slow), `nvidia-smi` shows no process | Update the NVIDIA driver; check `ollama ps` (should say `100% GPU`); reduce `OLLAMA_CONTEXT_LENGTH` to 4096 |
| `CUDA out of memory` | Only one model loaded (`OLLAMA_MAX_LOADED_MODELS=1`), close GPU-heavy apps, or switch to profile `tiny` |
| Testcontainers can't find Docker | Docker Desktop → Settings → General → "Expose daemon…" is not needed; make sure Docker Desktop is running, and restart IntelliJ |
| Port 5432 busy | A local Postgres install is running: stop the service or change the host port in compose |
| Backend can't reach Ollama from the container | Use `http://host.docker.internal:11434` (set in the `docker` profile) |
