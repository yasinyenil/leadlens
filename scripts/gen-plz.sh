#!/usr/bin/env bash
# Regenerates backend/src/main/resources/plz-de.csv: German postal codes with city and Bundesland (S1-07).
#
# Source: OpenStreetMap through the Overpass API, in 17 queries (well inside the 50/day of docs/08):
#   1. one per Bundesland: every `boundary=postal_code` relation inside it. This is the authoritative list -
#      if a postal code is not here, it does not exist, which is exactly what the address validation of
#      docs/09 needs.
#   2. one for all of Germany: `place` nodes that carry a `postal_code`, restricted to the settlement levels
#      that are actual municipalities (city, town, village, hamlet). This is where the city names come from.
#
# City coverage is deliberately "best effort": OSM does not model "postal code X belongs to city Y" as data,
# so a postal code without a matching place node keeps an empty city. Every postal code still gets its
# Bundesland, and the extractor treats an empty city as "no opinion", not as "wrong".
#
# The result is committed; run this only when the data needs refreshing.
#   ./scripts/gen-plz.sh
#
# Contains data (c) OpenStreetMap contributors, ODbL. The generated file carries the same attribution.
set -euo pipefail
cd "$(dirname "$0")"

CONTACT="${LEADLENS_CRAWLER_CONTACT_EMAIL:-}"
[ -n "$CONTACT" ] || { echo "Set LEADLENS_CRAWLER_CONTACT_EMAIL first (Overpass wants a contact address)." >&2; exit 1; }
UA="LeadLensBot/1.0 (+mailto:$CONTACT)"
ENDPOINT="https://overpass-api.de/api/interpreter"
RAW=".plz-raw"
OUT="../backend/src/main/resources/plz-de.csv"
mkdir -p "$RAW"

STATES="DE-BW DE-BY DE-BE DE-BB DE-HB DE-HH DE-HE DE-MV DE-NI DE-NW DE-RP DE-SL DE-SN DE-ST DE-SH DE-TH"

# Overpass answers 429 or 504 when it is busy. Backing off and retrying is the documented way to behave.
overpass() {  # $1 = query, $2 = output file
  local attempt=1
  while [ $attempt -le 5 ]; do
    if curl -sS --fail --max-time 900 -A "$UA" --data-urlencode "data=$1" "$ENDPOINT" -o "$2"; then
      sleep 10   # docs/08: one Overpass query at a time, 10 s apart
      return 0
    fi
    echo "  busy, retrying in $((attempt * 60))s ..." >&2
    sleep $((attempt * 60))
    attempt=$((attempt + 1))
  done
  echo "Overpass kept refusing; try again later." >&2
  return 1
}

for code in $STATES; do
  target="$RAW/$code.csv"
  [ -s "$target" ] && { echo "$code already fetched"; continue; }
  echo "Fetching postal code areas of $code ..."
  overpass "[out:csv(\"postal_code\",\"ref\",\"name\";false;\";\")][timeout:600];
            area[\"ISO3166-2\"=\"$code\"][\"admin_level\"=\"4\"]->.bl;
            rel(area.bl)[\"boundary\"=\"postal_code\"];
            out tags;" "$target"
done

if [ ! -s "$RAW/places.csv" ]; then
  echo "Fetching municipalities with a postal code ..."
  overpass '[out:csv("postal_code","name","place";false;";")][timeout:600];
            area["ISO3166-1"="DE"]["admin_level"="2"]->.de;
            node(area.de)["place"~"^(city|town|village|hamlet)$"]["postal_code"];
            out tags;' "$RAW/places.csv"
fi

node ./merge-plz.mjs "$RAW" "$OUT"
echo "Wrote $OUT ($(($(wc -l < "$OUT") - 2)) postal codes)"
