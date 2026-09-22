#!/bin/sh
# Daily pg_dump at 02:30 local container time, keep 7 dumps.
set -eu
while true; do
  now=$(date +%s); target=$(date -d "today 02:30" +%s 2>/dev/null || date +%s)
  [ "$now" -ge "$target" ] && target=$((target + 86400))
  sleep $((target - now))
  f="/backups/leadlens-$(date +%Y%m%d).dump"
  PGPASSWORD="$POSTGRES_PASSWORD" pg_dump -h postgres -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc -f "$f" && echo "backup ok: $f"
  find /backups -name 'leadlens-*.dump' -mtime +7 -delete
done
