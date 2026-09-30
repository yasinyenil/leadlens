# 08 — Data Sources

Every connector implements `collection.spi.SourceConnector`:
```java
public interface SourceConnector {
    SourceType type();
    Stream<RawDocumentDraft> fetch(CampaignRunContext ctx);  // lazily fetched, stored in batches of 100
}
```
All HTTP goes through `PoliteHttpClient`: identifying UA `LeadLensBot/1.0 (+mailto:${LEADLENS_CRAWLER_CONTACT_EMAIL})`,
per-host token bucket, retry with exponential backoff on 429/5xx (max 3), honours `Retry-After`, robots.txt for websites.
Documented APIs (Overpass, Nominatim, Jobsuche) are listed in `leadlens.http.api-hosts` and are not checked against
robots.txt; the operator's usage policy is honoured instead: Overpass one query at a time, ≥ 10 s apart, ≤ 50/day;
Nominatim 1 req/s with results cached (OSMF usage policy); Jobsuche 1 req/s with its documented key (ADR-0014).

## Source matrix
| # | Source | Phase | What we get | Access | Limits we enforce | Legal status |
|---|---|---|---|---|---|---|
| 1 | **OpenStreetMap – Overpass API** | 1 | Named POIs/buildings/offices: name, tags, address, coords, website, phone | Public, no key | 1 query at a time (slot checked via `/api/status`), `[timeout:120]`, one statement per query, ≤ 50 queries/day, split big regions into Kreise | ODbL: allowed, requires attribution "© OpenStreetMap contributors"; derived DB = share-alike only if published |
| 2 | **Company websites** | 1 | Impressum (legal name, address, register no., VAT ID, managing directors, phone, email), about text, careers | HTTP | robots.txt, 1 req / 5 s per host, ≤ 5 pages/domain/run, re-crawl ≥ 30 days | Publicly required info (§5 DDG Impressum). Collected for B2B research. GDPR applies to persons (12) |
| 3 | **Bundesagentur für Arbeit – Jobsuche API** | 2 | Job postings: employer, title, place, coords, date, refnr → intent signals | REST, public client key `X-API-Key: jobboerse-jobsuche` (documented by bund.dev/bundesAPI) | 1 req/s, `size=100`, `veroeffentlichtseit=30` | Public job-board data. Employer names are business data |
| 4 | **CSV import** | 1 | Lists the user legitimately has (trade-fair exhibitor lists, association members, own CRM exports) | Upload | 10 MB/file | User is responsible for the list's origin. Import asks for the source label |
| 5 | **Manual entry** | 1 | Any field, including LinkedIn URL | UI | — | — |
| 6 | **Nominatim** (geocoding only) | 1 | Coordinates for addresses without coords | Public | **1 req/s**, results cached forever in `location.geom` | OSMF usage policy: allowed at this volume with UA + caching |
| 7 | **Wikidata SPARQL** | 3 | Larger companies: industry, employees, website, HQ | Public | 1 query at a time | CC0 |
| 8 | **Google Places API (New)** | 3, optional | Discovery of businesses + website URL | API key, billing account with a quota cap | Daily quota cap set in Cloud Console (e.g. 300 requests/day) | Google ToS: only `place_id` may be stored long-term. We store `place_id`, then crawl the website ourselves (ADR-0008) |

### Excluded sources (enforced by CLAUDE.md "do not" list)
| Source | Why | What to do instead |
|---|---|---|
| LinkedIn / Xing | ToS forbids automated collection; account bans; personal data | Manual research; paste profile URL into `person.linkedin_url` |
| Google Maps / Search scraping | ToS | Places API (source 8) |
| Indeed, StepStone | ToS forbids scraping | BA Jobsuche covers most German postings |
| handelsregister.de | No API; strict rate limit (≈60 req/h) and ToS | Register number comes from the Impressum; the user can check the register manually |

## 1. Overpass details
Endpoint: `https://overpass-api.de/api/interpreter` (POST `data=`).
Keyword → OSM tags mapping comes from `campaign_keyword` rows of kind `OSM_TAG`. They are suggested by the LLM from a built-in
list of known tags (`osm-tag-catalog.json`, shipped with the app) and approved by the user. **One statement per query.** A union of a dozen statements over a whole Bundesland is refused by the public instance
with `runtime error: … Dispatcher_Client::request_read_and_idx::timeout. The server is probably too busy`, while the
same statements asked one after another are all answered (S3-14). So each tag, and each primary key of the name
search, is its own query:
```
[out:json][timeout:120];
area["ISO3166-2"="DE-NW"]["admin_level"="4"]->.searchArea;
nwr["industrial"="warehouse"](area.searchArea);
out center tags;
```
A query that still fails costs only its own tag: the run keeps what the other queries found and is only FAILED when
every one of them failed. An error can also arrive as HTTP 200 with an HTML page or a `remark`, so the body is
checked, not just the status.

**Slots.** The instance runs a limited number of queries at a time per client (`Rate limit: 2`) and answers 429 while
they are busy. Before every query `GET /api/status` of the same instance is read; when it announces
`Slot available after: …, in N seconds`, the run waits that long (at most `leadlens.overpass.max-slot-wait`, 120 s).
An instance that does not answer `/api/status` is simply asked. Queries are also serialised across campaigns: the
rate limit only spaces out when a query *starts*, so two campaigns running at once still had two queries in flight
and earned 429 and 504 from each other.

Rules: a name regex is always combined with a primary tag (`office`, `shop`, `craft`, `industrial`, `building`, `amenity`, `plant:source`) because a bare name regex over a whole Bundesland times out.

**A name regex is only asked of a radius, never of a Bundesland** (S3-19). Pairing it with a primary tag is not enough:
Overpass has no index on `name`, so it has to scan every element carrying the key. Measured against the public instance
on `DE-BW` with five search terms:

| statement | answer |
|---|---|
| `nwr["building"="warehouse"](area.DE-BW)` | 200, 788 KB, 23 s |
| `nwr["name"~"…",i]["industrial"](area.DE-BW)` | 200, 339 bytes, **110 s** |
| the same with `["office"]`, `["shop"]`, `["craft"]`, `["building"]` | **504** `Dispatcher_Client::request_read_and_idx::timeout` |

Those 504s were retried three times each, and that is what broke the run: a query the client abandons keeps running on
the instance for the full `[timeout:120]`, holding one of the four slots it grants us, so within a minute all four
slots held our own dead queries and the instance stopped completing TLS handshakes from this address at all — the run
ended with `HttpConnectTimeoutException` on all twelve statements, which reads like a network outage and is not one.
Three rules follow, and all three are enforced in code:

- the client's read timeout for a host must **exceed** the timeout it asks that host for (`leadlens.http.host-read-timeout`,
  180 s for Overpass against `[timeout:120]`) — abandoning work the server is still doing is worse than waiting;
- a 504 **is** retried, but never sooner than the host's own delay. The dispatcher timeout is not a verdict on the
  query: over one hour the same `building=warehouse` statement over DE-BW answered 200 in 23 s, 200 in 18 s and 504 in
  12 s, with all slots free and nothing of ours running, while `industrial=logistics` went from 504 to 200 in 0.9 s.
  It means "this server was contended just now", so the retry is right and a two-second retry is not;
- after **two refusals in a row** the connector stops asking and reports what it has: two in a row is not one heavy tag,
  it is an instance that has stopped answering us.

**`overpass-api.de` is two servers, and the slot check has to follow the query** (S3-19). The name resolves to four
addresses belonging to two independent instances, which `/api/status` names in its `Announced endpoint:` line:

| server | rate limit |
|---|---|
| `lambert.openstreetmap.de` | 4 slots |
| `gall.openstreetmap.de` | 2 slots |

Each keeps its own slot budget and its own load, so reading the slots of one and then sending the query over a
connection that reaches the other makes the wait meaningless. The connector therefore reads `/api/status`, takes the
announced host, and sends that query to that host — but only when the host is already in `leadlens.http.api-hosts`, so a
redirect to somewhere unexpected cannot make us query a site whose robots.txt nobody asked (ADR-0014). Both names are in
the list, with the same 10 s delay and 180 s read timeout as `overpass-api.de`.

The search terms are not lost. They are what Jobsuche, Wikidata and the website crawl search by; Overpass contributes
the geography, which is what it is good at.

**Renewable power plants.** `plant:source=solar|wind|biogas|biomass|hydro` selects wind farms and solar parks (only
power plants carry that key; `power=generator`, which tags every rooftop panel, is deliberately not in the catalog).
A park is a place, not a company, so it is found for its `operator`: the statement requires `["operator"]`, the
operator becomes the organization and the park one of its locations. An operator that is not recognisably an
organization (no legal form, no word such as Stadtwerke, Energie, Wind, Bürger…) is skipped, because small parks are
often run by a farmer under their own name and docs/12 does not allow a private person to become a lead.
`external_id` = `node/123` / `way/456`. One raw document is created per element. Unchanged elements are skipped by `content_hash`.

## 2. Website crawler details
1. Seed URL: `website`/`contact:website` from OSM, from the Jobsuche employer site, the CSV, or Places.
2. Fetch `/`, then follow at most 4 same-domain links whose text or href matches (case-insensitive):
   `impressum|imprint|legal-notice` (priority 1), `kontakt|contact` (2), `über-uns|ueber-uns|about|unternehmen` (3), `karriere|jobs|career` (4).
3. Static fetch with jsoup. If the main text is shorter than 300 characters **and** the domain is flagged `needs_js`, Playwright renders the page (off by default).
4. Store raw HTML + `clean_text` (boilerplate removed: nav, footer, cookie banners except Impressum content).

## 3. Jobsuche details
`GET https://rest.arbeitsagentur.de/jobboerse/jobsuche-service/pc/v6/jobs?was={term}&wo={city|Bundesland}&umkreis={km}&angebotsart=1&veroeffentlichtseit=30&page={n}&size=100`
Header `X-API-Key: jobboerse-jobsuche`. Relevant fields: `ergebnisliste[]`, and per posting `referenznummer`, `firma`,
`stellenangebotsTitel`, `hauptberuf`, `stellenlokationen[0]{adresse{plz,ort,strasse,hausnummer},breite,laenge}`,
`datumErsteVeroeffentlichung`.
v4 was withdrawn and answers `403 No match found for request` since 2026 (S3-14); v6 renamed every field listed here.
Raw documents collected while the app spoke v4 are still read, by falling back to the old names
(`refnr`, `arbeitgeber`, `titel`, `beruf`, `arbeitsort`, `aktuelleVeroeffentlichungsdatum`).
- Each posting → `raw_document` (JSON) → organization candidate (employer) + `signal(JOB_POSTING)` with `external_id=referenznummer`.
- One search per approved SEED/EXPANDED term (≤ 10 per run), ≤ 5 pages of 100 each (`leadlens.jobsuche.*`). A posting found
  by two terms is stored once. `wo` is the Bundesland name of an ADMIN_AREA campaign; for a RADIUS campaign it is the
  place at the centre (Nominatim reverse geocoding, S2-09, cached) with `umkreis={radiusKm}`. 404/204 means "no results".
- The workplace (the first `stellenlokationen` entry) becomes a location of the employer, with `geocode_source=JOBSUCHE` when the posting
  carries coordinates. The signal links to `https://www.arbeitsagentur.de/jobsuche/jobdetail/{refnr}`.
- **Staffing agencies**: postings from Personaldienstleister (keyword list + LLM check "is this a staffing agency?") are flagged `is_staffing_agency` and do **not** create an intent signal for the agency itself.
  The keyword list (`extraction.StaffingAgencyDetector`) matches whole words in the employer name and the posting title
  (Zeitarbeit, Personaldienstleister, Arbeitnehmerüberlassung, Personalservice, … and the large agency brands) and
  ignores denials such as "keine Zeitarbeit". The LLM flag comes from the Impressum extraction and is accepted only when
  the page itself names the staffing business, because a wrong flag silences the company's postings. The flag is never
  removed automatically; the posting stays in `raw_document`.
- The API is unofficial but publicly documented. If it changes, the connector fails gracefully (`source_run.status=FAILED`) and the other sources continue.

## 7. Wikidata details (S3-09)
- Endpoint `https://query.wikidata.org/sparql`, one GET per run with `Accept: application/sparql-results+json`. The
  Query Service is a documented API (`leadlens.http.api-hosts`, ADR-0014): the Wikimedia User-Agent policy (the
  identifying `LeadLensBot` UA with contact address), one query at a time (`host-delay` 2 s) and its 60 s query limit
  apply instead of robots.txt. Data is CC0; exports still name it ("Wikidata (CC0)").
- The query (`WikidataQueryBuilder`) starts from the region, because every business in Wikidata is too many for 60 s:
  places inside the Bundesland (`?state wdt:P300 "DE-NW"`, `?hq wdt:P131+ ?state`) or around the centre
  (`wikibase:around` on the places' P625), then companies with that headquarters (P159), not dissolved (P576). A company
  matches when the German or English label of an industry, or its own name, contains a search term (case-insensitive; at
  most `leadlens.wikidata.max-terms` terms, default 10). At most `max-results` (500) companies.
- **The industry (P452) is OPTIONAL, not required** (S3-19). Requiring it contradicted the filter, which promises a
  match on the name *or* the industry: of the 6,301 companies Wikidata places in Baden-Württemberg only 1,629 carry an
  industry at all, so a name match was impossible for the other 4,672. "Müller – Die lila Logistik", "Rüdinger
  Spedition" and "AGS Car Logistik" are among the ones a search for "Logistik" now finds and did not before. Because
  `?industryName` can be unbound, the filter reads `BIND(COALESCE(?industryName, "") AS ?industryLabel)`, placed *after*
  the OPTIONAL — a BIND only sees what is bound above it.
- An empty result is a normal answer, not a fault. The Baden-Württemberg campaign searched for "Business Central",
  "Dynamics NAV" and "Navision": ERP product names that appear in no Wikidata industry label and in no company name, so
  the correct answer is nothing. Wikidata pays off for sector words ("Logistik", "Spedition", "Kühlhaus"), not for
  product names — those belong to Jobsuche and the website crawl.
- Per company: German name (English as fallback), official website (P856), employees (P1128, the largest value), the
  headquarters' name as city, postal code (P281), street address (P6375), coordinates (P625, only the company's own:
  a headquarters city's centre would put the pin in the wrong place), legal form (P1454, abbreviated to GmbH, AG, KG,
  …), industries. One raw document per item, `external_id` = the Q-id, `url` = its Wikidata page.
- `WikidataEntityMapper` turns a row into a candidate without the LLM: employees become the schema's size bands,
  industries the description ("Industry: Logistik, Lagerhaltung"), and the item id the evidence of every field. A
  website then goes to the crawler like any other, so the Impressum adds the registered name and the register entry.
- Source priority (docs/09 §5): WEBSITE > PLACES > WIKIDATA > OSM > JOBSUCHE > CSV. Wikidata's name is curated but is
  the common name ("Rheinlager Logistik"), so the Impressum's registered name still wins.

## 8. Google Places details (S3-10, optional, ADR-0008)
- Off unless `GOOGLE_PLACES_API_KEY` is set; without it a campaign's PLACES source fails with that message and
  nothing is sent to Google. Set a daily quota cap on the key in the Cloud Console; `leadlens.places.max-requests`
  (default 30 per run) is our own guard below it.
- Text Search (New): `POST https://places.googleapis.com/v1/places:searchText`, `X-Goog-FieldMask:
  places.id,places.websiteUri,nextPageToken` (nothing else is requested, so nothing else can be stored), body
  `{"textQuery": "<term> in <Bundesland>", "languageCode": "de", "regionCode": "DE", "pageSize": 20}` or, for a radius
  campaign, the term with `locationBias.circle` around the centre (at most 50 km, the API's limit). Up to 3 pages per
  term via `nextPageToken`, at most 10 terms.
- Stored: one raw document per place holding only `{"placeId": …}` (Google allows keeping place ids indefinitely).
  Not stored: every other Places field. The website is handed straight to our crawler (`WebsiteCrawls.enqueue` with
  no organization yet); the organization then comes from the company's own Impressum, with WEBSITE provenance. The
  crawl ledger records the domain we crawled, which is our crawl's record, not Places content. A place without a
  website adds nothing.
- `places.googleapis.com` is a documented API host (ADR-0014), 1 request/s.

## Attribution in the UI
The footer and exports show: "Contains data © OpenStreetMap contributors (ODbL) · Job data: Bundesagentur für Arbeit".

## Geocoding (S2-09)
- `shared.geo.Geocoder` is the only caller of Nominatim. Structured search (`street`, `postalcode`, `city`,
  `countrycodes=de`, `format=jsonv2`, `limit=1`) for addresses; `/reverse?zoom=10` for the place name at a point
  (city, town, village or municipality). Through `PoliteHttpClient`: 1 request/s, identifying User-Agent, no robots.txt
  (documented API, ADR-0014).
- Every answer is cached in `geocode_cache`, a miss included, keyed by the normalised question (reverse lookups by
  three decimals, about 100 m). Nothing is cached when Nominatim fails; the job stops and the next run carries on.
- `GeocodingJob` (every 15 min, 100 locations) fills `location.geom` only where it is empty, with
  `geocode_source = NOMINATIM`; OSM and Jobsuche coordinates are never replaced. An address Nominatim does not know is
  asked again after 90 days. `LEADLENS_GEOCODING_ENABLED=false` switches it off.

## CSV import (S2-10)
- Upload on the Import page: campaign, a **source label** (required; shown as the source of every company it adds),
  the file. The first rows are read in the browser and the columns mapped to LeadLens fields before anything is sent;
  headers such as Firma, Straße, PLZ, Ort, Telefon, Homepage are suggested automatically.
- Encoding UTF-8 (BOM allowed) or else Windows-1252 as German Excel saves it; separator `;`, `,` or tab, the most
  frequent one in the header outside quotes. Parsed with Apache Commons CSV (quotes, line breaks inside cells).
- Each row with a company name becomes a `raw_document` (source CSV, JSON of the mapped values plus label and row
  number) of the import's `source_run`, and then the usual pipeline: entity resolution, website crawl of a mapped
  website, classification, scoring. Rows without a name are skipped and reported.
- `external_id` = label + name + postal code, so re-uploading the same list stores nothing again (`rows_unchanged`).
- Source priority stays lowest (docs/09 §5): a CSV fills gaps, it never overwrites what OSM or an Impressum said.
  Provenance evidence reads "<label>, row <n>".
- Limits: 10 MB and 50,000 rows per file; the whole file is one transaction, so a failed import leaves nothing behind.
