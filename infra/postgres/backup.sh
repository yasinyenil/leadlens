#!/bin/sh
# pg_dump into /backups, keeping 7 dumps.
#   (no argument) : daily at 02:30 local container time (the `backup` compose service)
#   once          : one dump now, then exit — used for on-demand backups and by the restore runbook
# See docs/runbooks/backup-restore.md.
set -eu

dump() {
  f="/backups/leadlens-$(date +%Y%m%d-%H%M%S).dump"
  PGPASSWORD="$POSTGRES_PASSWORD" pg_dump -h "${POSTGRES_HOST:-postgres}" -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc -f "$f"
  echo "backup ok: $f"
  find /backups -name 'leadlens-*.dump' -mtime +7 -delete
}

if [ "${1:-}" = "once" ]; then
  dump
  exit 0
fi

while true; do
  now=$(date +%s); target=$(date -d "today 02:30" +%s 2>/dev/null || date +%s)
  [ "$now" -ge "$target" ] && target=$((target + 86400))
  sleep $((target - now))
  dump || echo "backup FAILED" >&2
done
