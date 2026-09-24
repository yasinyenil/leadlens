#!/usr/bin/env bash
# Regenerates backend/src/main/resources/regions-de.geojson: the 16 Bundesland boundaries (S1-01).
#
# Source: OpenStreetMap admin_level=4 relations, fetched through Nominatim (one request per second,
# identifying User-Agent, as the OSMF usage policy requires). Simplified to ~1 km with
# scripts/simplify-regions.mjs, so no GDAL/ogr2ogr installation is needed.
#
# Run it only when the boundaries need refreshing; the result is committed.
#   ./scripts/gen-regions.sh
set -euo pipefail
cd "$(dirname "$0")"

CONTACT="${LEADLENS_CRAWLER_CONTACT_EMAIL:-}"
[ -n "$CONTACT" ] || { echo "Set LEADLENS_CRAWLER_CONTACT_EMAIL first (Nominatim requires a contact address)." >&2; exit 1; }
UA="LeadLensBot/1.0 (+mailto:$CONTACT)"
RAW=".regions-raw"
mkdir -p "$RAW"

# ISO 3166-2 code | percent-encoded query | name with \u escapes.
# This file stays pure ASCII on purpose: Git Bash mangles UTF-8 in command arguments, which silently turns
# "Baden-Württemberg" into a query Nominatim cannot match.
STATES="
DE-BW|Baden-W%C3%BCrttemberg|Baden-Württemberg
DE-BY|Bayern|Bayern
DE-BE|Berlin|Berlin
DE-BB|Brandenburg|Brandenburg
DE-HB|Bremen|Bremen
DE-HH|Hamburg|Hamburg
DE-HE|Hessen|Hessen
DE-MV|Mecklenburg-Vorpommern|Mecklenburg-Vorpommern
DE-NI|Niedersachsen|Niedersachsen
DE-NW|Nordrhein-Westfalen|Nordrhein-Westfalen
DE-RP|Rheinland-Pfalz|Rheinland-Pfalz
DE-SL|Saarland|Saarland
DE-SN|Sachsen|Sachsen
DE-ST|Sachsen-Anhalt|Sachsen-Anhalt
DE-SH|Schleswig-Holstein|Schleswig-Holstein
DE-TH|Th%C3%BCringen|Thüringen
"

for entry in $STATES; do
  code="${entry%%|*}"
  rest="${entry#*|}"
  query="${rest%%|*}"
  name="${rest#*|}"
  target="$RAW/$code.json"
  if [ -s "$target" ]; then
    echo "$code already fetched"
    continue
  fi
  echo "fetching $code"
  curl -sS "https://nominatim.openstreetmap.org/search?q=$query,%20Deutschland&format=json&polygon_geojson=1&limit=1" \
    -H "User-Agent: $UA" \
    -o "$RAW/$code.raw.json"
  node -e "
    const fs = require('fs');
    const [hit] = JSON.parse(fs.readFileSync('$RAW/$code.raw.json', 'utf8'));
    if (!hit || !hit.geojson) { throw new Error('no polygon for $code'); }
    if (hit.class !== 'boundary') { throw new Error('$code resolved to ' + hit.class + '/' + hit.type + ', not a boundary'); }
    fs.writeFileSync('$target', JSON.stringify({ code: '$code', name: '$name', osmId: hit.osm_id, geojson: hit.geojson }));
  "
  rm -f "$RAW/$code.raw.json"
  sleep 1 # Nominatim usage policy: max 1 request per second
done

node simplify-regions.mjs "$@"
echo "Raw responses stay in scripts/$RAW (git-ignored); delete them to force a refetch."
