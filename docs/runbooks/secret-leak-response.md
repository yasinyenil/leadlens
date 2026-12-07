# Runbook — a secret was committed

The repository is public. Anything that was ever pushed is in every clone and fork made since, in GitHub's caches
and possibly in search indexes. **Rewriting history does not take a secret back; replacing the secret does.** History
cleanup only stops new clones from receiving it.

## Order of work

1. **Rotate first** (minutes, not days). The old value must stop working everywhere it was used.
2. Remove it from the current tree and make sure it cannot come back (`.gitignore`, push protection).
3. Optionally rewrite history, after rotation, and only with everyone's work pushed.
4. Write down what happened below.

## 1. Rotate

| Secret | How |
|---|---|
| LeadLens admin password | new password → `htpasswd -bnBC 12 "" '<new>' \| tr -d ':\n'` (or `docker run --rm httpd:2.4-alpine htpasswd ...`) → `LEADLENS_ADMIN_PASSWORD_HASH` in `.env` → restart the backend. Existing sessions die with the restart (sessions are in memory). |
| `POSTGRES_PASSWORD` | `docker compose exec postgres psql -U leadlens -c "ALTER USER leadlens PASSWORD '<new>'"`, then `.env`, then restart the backend |
| `GRAFANA_ADMIN_PASSWORD` | `docker compose exec grafana grafana cli admin reset-admin-password '<new>'`, then `.env` |
| `LEADLENS_METRICS_TOKEN` | `openssl rand -hex 32` → `.env` → restart backend and Prometheus |
| `GOOGLE_PLACES_API_KEY` | Google Cloud Console → Credentials → regenerate, restrict to the Places API |
| Any password reused elsewhere | change it there too. A leaked password is public: assume it is in every wordlist. |

## 2. Keep it out

- `.env` is git-ignored; secrets go there or into the environment, never into `.env.example`, docs or comments.
- GitHub → Settings → *Code security*: turn on **Secret scanning** and **Push protection** (free for public repos).
  Push protection rejects a push that contains a recognised secret before it reaches GitHub.
- Settings → *Branches*: protect `main` (require PRs and the CI checks, no force pushes).

## 3. Rewrite history (optional)

Only after rotation. Every open branch and every clone must be re-cloned afterwards; open PRs break.

```bash
pip install git-filter-repo
git clone --mirror https://github.com/<owner>/leadlens.git leadlens-mirror && cd leadlens-mirror
printf '%s\n' '<the leaked value>==>REMOVED' > ../replacements.txt     # one line per secret
git filter-repo --replace-text ../replacements.txt
git push --force --mirror
```

Then ask GitHub Support to purge cached views of the old commits (the old SHAs stay reachable by URL until they do),
and delete stale forks you own. Forks owned by others keep the secret: that is why step 1 comes first.

## Incidents

### 2026-09 — admin password in `.env.example`
- Commit `116a9ed` (2026-09-25) added a plaintext admin password (as a comment) and a malformed bcrypt hash to
  `.env.example`; `69ea597` (2026-09-26) removed it from the tree, but it stayed in history.
- Found in a security review on 2026-12-07.
- Done: the containerised app now refuses to start without a hash and rejects malformed hashes; brute-force lockout
  added; this runbook.
- To do by the owner: rotate the admin password (and anything that shares it), turn on secret scanning and push
  protection; history rewrite decided separately.
