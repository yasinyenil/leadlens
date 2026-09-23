# Runbook — backup & restore (S0-04)

The `backup` container (same image as `postgres`) writes `pg_dump -Fc` archives to `infra/backups/`
(`leadlens-YYYYMMDD-HHMMSS.dump`) daily at 02:30 container time and deletes dumps older than 7 days.
All commands run from the repository root.

## Check that backups are running
```bash
docker compose -f infra/docker-compose.yml logs --tail 20 backup
ls -l infra/backups/
```
A successful run logs `backup ok: /backups/leadlens-<timestamp>.dump`.

## Take a backup now (before a migration, or before restoring)
```bash
docker compose -f infra/docker-compose.yml run --rm --entrypoint /bin/sh backup /backup.sh once
```

## Restore a dump
This overwrites the current database. Take a fresh dump first (previous step).
```bash
docker compose -f infra/docker-compose.yml exec -T postgres \
  pg_restore -U leadlens -d leadlens --clean --if-exists < infra/backups/<file>.dump
```
`--if-exists` avoids errors for objects the dump drops but the target database does not have.
Stop the backend first (`Ctrl+C` in `bootRun`, or `docker compose --profile app stop backend`), because
`--clean` drops tables that open connections may still hold.

Then verify:
```bash
docker compose -f infra/docker-compose.yml exec -T postgres \
  psql -U leadlens -d leadlens -c "\dt leadlens.*" -c "select extname from pg_extension order by 1"
```

**Verified on 2026-09-23** (S0-04): created a probe table, dumped, dropped the table, restored with the command above,
and the row came back. Extensions survive the restore because they live in `public` and the dump recreates them.

## Off-site copy (weekly, manual)
Copy the newest dump to external storage or an encrypted cloud drive (docs/04, docs/12: the copy must be encrypted).
```bash
cp "$(ls -t infra/backups/*.dump | head -1)" /d/leadlens-offsite/
```

## Recreate the database from scratch
The init script `infra/postgres/init/01-extensions.sql` only runs on an **empty** volume. After changing it:
```bash
docker compose -f infra/docker-compose.yml down -v   # deletes pgdata, take a dump first
docker compose -f infra/docker-compose.yml up -d --build --wait
```
Flyway then rebuilds the schema on the next backend start (S0-06 onwards).
