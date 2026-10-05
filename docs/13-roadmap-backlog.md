# 13 — Roadmap & Backlog

Assumption: part-time, **~10–12 h/week** alongside a full-time job, with Claude Code doing most of the typing.
Each phase ends with a tagged release and a README/screenshot update (portfolio).

```mermaid
gantt
  dateFormat YYYY-MM-DD
  axisFormat %d.%m
  section Phase 0 Foundation
  S0 setup, CI, auth, schema, LLM gateway :p0, 2026-09-28, 7d
  section Phase 1 MVP (v0.1)
  Campaigns, OSM, crawler, extraction, leads UI, map :p1, after p0, 28d
  section Phase 2 Intelligence (v0.2)
  Jobsuche, taxonomy, embeddings, ER, scoring, dashboard :p2, after p1, 21d
  section Phase 3 Product (v1.0)
  CRM-lite, export, compliance, observability, e2e, extras :p3, after p2, 28d
```

Story format: **ID — title** · dependencies · acceptance criteria (AC). Tick the ACs when they are done.

## Phase 0 — Foundation (v0.0)
**S0-01 — Repo & CI skeleton** · deps: none
- [ ] GitHub repo with this starter pack, branch protection on `main`
- [ ] `ci.yml` jobs run (backend/frontend jobs skip gracefully until the folders have code)
- [ ] Dependabot, PR template, issue templates active

**S0-02 — Backend project init** · deps: S0-01
- [x] Spring Boot 4.1 / Java 25 / Gradle Kotlin DSL with version catalog in `backend/`, package `dev.leadlens`
- [x] Deps: web, validation, data-jpa, flyway, postgres, security, actuator, micrometer-prometheus, springdoc, spring-modulith (core, jpa events, test, docs), spring-ai ollama, jobrunr boot-4 starter, hibernate-spatial, hibernate-vector, jsoup, crawler-commons, libphonenumber; test: testcontainers postgresql, wiremock, assertj
  *(Modulith events use the **JDBC** event publication registry, not the JPA one: it creates its own table, as docs 02/07 describe, and works with `ddl-auto=validate`. It still joins JPA transactions.)*
- [x] Empty module packages with `package-info.java` (`@ApplicationModule`); `ModularityTests` green
- [x] `test` vs `integrationTest` tasks (JUnit tag `integration`), Spotless, JaCoCo, `exportOpenApi` task
- [x] `application.yml` with profiles `dev`, `test`, `docker`; LLM profile map as in doc 04
- [x] `scripts/claude-setup.sh` works in a fresh Ubuntu container

**S0-03 — Frontend project init** · deps: S0-01
- [x] Angular 22 workspace in `frontend/` (standalone, zoneless, SCSS, routing), Angular Material M3 theme with light/dark
  *(`color-scheme: light dark`, so the theme follows the OS setting; both verified in the browser)*
- [x] ESLint + Prettier, Vitest, Playwright skeleton, `proxy.conf.json`, `gen:api` script
  *(`gen:api` needs a JDK, because openapi-generator is a Java tool — the client committed here was generated with the
  pinned generator 7.25.0. The generated folder is excluded from ESLint and Prettier.)*
- [x] App shell: toolbar, side nav (Dashboard, Campaigns, Leads, Review, Settings), footer attribution
  *(each nav entry is a lazy-loaded placeholder feature; real pages come with their own stories)*

**S0-04 — Local infrastructure** · deps: S0-01
- [x] `infra/docker-compose.yml` up. The DB has extensions postgis, vector, pg_trgm and unaccent (verified by an integration test)
  *(`DatabaseExtensionsIT` also proves they are usable through the app's `search_path`. The init script now pins them to
  schema `public`; without that they landed in `leadlens` whenever `POSTGRES_USER=leadlens`.)*
- [x] Backup container writes a dump. The restore command is tested once and documented
  *(`backup.sh once` takes an on-demand dump; restore verified end to end, see `docs/runbooks/backup-restore.md`.)*

**S0-05 — Authentication** · deps: S0-02, S0-03
- [x] Session login with admin user from env (bcrypt); `/auth/me`; CSRF cookie repo; 401 → Angular redirects to login
  *(A blank `LEADLENS_ADMIN_PASSWORD_HASH` makes the app generate a random password and log it, so a fresh checkout runs.
  Since Spring Security 6 the CSRF token is lazy, so a `CsrfCookieFilter` renders it on every request — without it the SPA
  would have no XSRF-TOKEN cookie for its first POST, which is the login itself. The saved-request cache is disabled, so
  anonymous 401s no longer create a session.)*
- [x] Actuator health is public, everything else requires auth
  *(`AuthenticationIT` runs over real HTTP with a cookie-aware client: MockMvc has no servlet container and never emits a
  JSESSIONID cookie. Note `/actuator/prometheus` now requires auth, so S3-06 must give Prometheus a way in.)*

**S0-06 — Baseline schema** · deps: S0-02, S0-04
- [x] Flyway migrations implement doc 07 DDL. An integration test migrates an empty Testcontainers DB successfully
  *(`BaselineSchemaIT`, 8 tests. Additions to the doc-07 DDL, all recorded in doc 07: `created_at`/`updated_at` with a
  trigger, `organization.search_vector` for the full-text `q` filter, FK indexes, and `nulls not distinct` on the
  `raw_document` dedup key. Ships `dev.leadlens.shared.Uuids` (UUIDv7), since the JDK has no v7 generator. Tables that
  docs 09/10 need but doc 07 never defined — merge candidates, CSV imports, campaign runs — stay with their own
  stories: S2-05, S2-10.)*

**S0-07 — LLM gateway** · deps: S0-02
- [x] `LlmGateway` with Spring AI Ollama, profile-based model selection, timeout 120 s, logging to `llm_call`
  *(timeout via `spring.http.client.read-timeout`, which is what Spring AI's Ollama client uses)*
- [x] `FakeChatModel`/`FakeEmbeddingModel` for tests; `/api/v1/system/llm` shows health + models
  *(the fakes live in `src/main` under `extraction.internal.llm.fake`, because `LEADLENS_LLM_PROFILE=fake` is also used
  by the containerised app for e2e, where test classes are absent. CLAUDE.md updated.)*
- [x] Manual check on the PC: `qwen3.5:2b-q4_K_M` answers through the gateway, `ollama ps` shows 100 % GPU
  *(repeatable as `./gradlew llmSmoke`, tag `llm`, never in CI. `ollama ps` during the run: 1.7 GB, 100 % GPU, 8192
  context. The documented `qwen3:4b` does not fit 4 GB — see ADR-0013 and ADR-0012 for the module boundaries.)*

## Phase 1 — MVP (v0.1)
**S1-01 — Campaign API** · deps: S0-06 — CRUD per doc 10; region types ADMIN_AREA and RADIUS; validation; tests. Ships `regions-de.geojson` (16 Bundesländer, simplified to ~1 km tolerance), generated once from OSM admin boundaries (`admin_level=4`) by `scripts/gen-regions.sh` (Overpass + `ogr2ogr`/mapshaper) and committed
- [x] CRUD: list (cursor pagination, archived hidden), create, read, patch, archive, plus `GET /campaigns/regions`
- [x] ADMIN_AREA resolves the Bundesland polygon; RADIUS stores the centre and a PostGIS buffer, so every later query
  uses one column. POLYGON is rejected with a clear message until S1-02 can draw one
- [x] Validation: region fields per type, unknown region code, empty sources, Spring cron expression
- [x] `regions-de.geojson` (16 regions, ~209 kB, 3.8k points) + `scripts/gen-regions.sh`, `scripts/simplify-regions.mjs`
- [x] `RegionCatalogTest` (5) and `CampaignApiIT` (15, incl. NRW area ≈ 34.000 km², Düsseldorf/Köln inside, München
  outside, 25 km buffer ≈ 1.960 km²)
- *Decisions:* boundaries come from **Nominatim** (1 req/s, identifying UA) and are simplified by a small
  Ramer–Douglas–Peucker script, instead of Overpass + ogr2ogr: no GDAL install, and Overpass returns raw OSM relations
  that still need assembling. A migration widens `region_polygon` to `geography(MultiPolygon)`, because Bundesländer
  have islands and exclaves (doc 07 updated). The geography columns are written and read through PostGIS expressions,
  not mapped in JPA.
**S1-02 — Campaign wizard UI (basic)** · deps: S1-01, S0-03 — steps keyword, region, sources, and save; list page
- [x] `/campaigns` lists the campaigns (name, region, sources, status, created) with cursor paging and a
  **Run now** button that calls the S1-12 trigger and shows the backend's 409 reason when a run is refused
- [x] `/campaigns/new`: a linear stepper with Keywords (name, search terms and OSM tags as chips), Region
  (Bundesland select from `GET /campaigns/regions`, or centre + radius slider 1–300 km), Sources and Review;
  **Create** and **Create and run**
- [x] Keywords are saved through `PUT /campaigns/{id}/keywords` as approved, because the operator typed them; an OSM
  tag is checked for `key=value` in the chip input, the same rule the backend applies
- [x] 11 frontend tests (5 list, 6 wizard)
- *Decisions:* only OpenStreetMap can be ticked. Company websites are followed automatically from what OSM finds, and
  Jobsuche/Places have no connector yet, so they are shown disabled with the reason instead of being saved and then
  SKIPPED on every run. At least one OSM tag is required, because the Overpass connector refuses a run without one.
- *Decisions:* the region is entered as coordinates, not by clicking a map; the map click of docs/11 comes with the
  full wizard together with the LLM step (S1-11), taxonomy (S2-03) and schedule (S2-08).
**S1-03 — PoliteHttpClient** · deps: S0-02 — per-host rate limit, robots.txt cache (24 h), UA, retries, metrics; unit tests with WireMock (429 + Retry-After, robots disallow)
- [x] `shared.http.PoliteHttpClient`: per-host delay (default 5 s, per-host overrides for Jobsuche/Nominatim/Overpass),
  robots.txt via crawler-commons cached 24 h, identifying UA, retries on 429/5xx honouring `Retry-After`,
  Micrometer metrics (`leadlens.http.requests|retries|request.duration|robots.blocked`)
- [x] `PoliteHttpClientTest`: 16 WireMock tests incl. 429 + Retry-After, absurd Retry-After, robots disallow (also
  agent-specific), robots 404 vs 5xx, cache reuse and expiry, backoff, UA header, ISO-8859-1 decoding
- *Decisions:* fetching **fails** without `LEADLENS_CRAWLER_CONTACT_EMAIL`, because an anonymous crawler is not
  defensible (docs/08, docs/12). Built on the JDK `HttpClient` instead of `RestClient` (doc 03) for retry and status
  control; gzip/deflate and the response charset are handled explicitly, which German ISO-8859-1 Impressum pages need.
  robots `Crawl-delay` is parsed and, since S1-06, applied: the larger of it and the configured delay wins.
**S1-04 — Overpass connector** · deps: S1-03, S1-01
- [x] Ships `osm-tag-catalog.json` (~150 business-relevant tag=value pairs with German/English descriptions: `office=*`, `shop=*`, `craft=*`, `industrial=*`, `building=warehouse|industrial|commercial`, `amenity` subset), curated by hand + taginfo, committed
  *(149 entries across the six primary keys; the query builder silently drops anything not in the catalog, so a
  hallucinated tag can never reach Overpass)*
- [x] Builds the query from approved OSM_TAG + SEED keywords and the campaign region; stores raw documents; skips unchanged ones by hash
  *(`collection.spi.SourceConnector` + `OverpassConnector`; POST through `PoliteHttpClient`, since Overpass QL does not
  fit in a URL. A name regex is always paired with a primary tag, as doc 08 requires. Unnamed elements are dropped.
  Dedup is `on conflict (source, external_id, content_hash) do nothing`, and a `source_run` row records the stats.)*
- [x] WireMock test with a recorded Overpass response (fixture in `src/test/resources/fixtures/overpass/`)
  *(18 unit tests + `OverpassCollectionIT` (6) end to end: first run stores 3 of 4 elements, the re-run stores none,
  an element changed at the source is stored as a new version, and a 504 leaves a FAILED `source_run`.)*
- *Decisions:* a failing connector **returns** a FAILED result instead of throwing — rethrowing rolled back the
  `REQUIRES_NEW` transaction and took the FAILED row with it, which is the opposite of what doc 08 §3 wants.
  `PoliteHttpClient` gained `post()`.
**S1-05 — OSM → organization** · deps: S1-04, S0-06 — maps tags (`name`, `addr:*`, `website`, `phone`, `operator`) to a candidate; ER rules 1–2; location with geom; provenance rows
- [x] `extraction.OsmElementMapper`: name, `addr:*` (street + housenumber), `website`/`contact:website`, phones
  normalised to E.164, emails, `operator`/`brand`/`alt_name` as aliases, node lat/lon or way/relation `center`
- [x] ER rules 1–2 in `organization.internal.OrganizationResolver`; rule 1 (register) has no source until S1-06, rule 2
  (registrable domain via Guava `InternetDomainName`) merges, with free-mail and site-builder domains excluded
- [x] `location` with `geography(Point)` from the element's coordinates, upserted per `osm_id`; contact points;
  `field_provenance` row per field, method `SOURCE_FIELD`, pointing at the raw document
- [x] First real use of the **Modulith event registry**: `collection` publishes `RawDocumentStored`, `organization`
  consumes it with `@ApplicationModuleListener`. `OsmToOrganizationIT` (6) covers the chain
- *Decisions:* per ADR-0012 the listener lives in `organization`, not `extraction` — doc 02's module table and data flow
  are corrected accordingly, and `OrganizationCandidateExtracted` is no longer needed. Guava was added for
  `InternetDomainName`, which doc 09 §5 already prescribes. Test domains use real TLDs, because `.example` is not on the
  public suffix list and would silently yield no domain at all.
**S1-06 — Website crawler** · deps: S1-03, S1-05 — per doc 08 §2; enqueued for new domains; clean_text; tests with a local fixture site
- [x] Seed URL from the OSM `website` tag; at most 5 pages per domain: the start page plus the Impressum, contact,
  about and careers links, chosen by `LinkSelector` from link text *and* href (many sites link the Impressum as `/site/12`)
- [x] `CleanText` (jsoup): scripts, navigation, cookie banners and footers out — except when the element contains
  Impressum wording, because the legally required data is very often exactly in the footer. Block elements become
  lines, which is what the address rules of S1-07 need
- [x] Enqueued per registrable domain through `collection.WebsiteCrawls`, claimed in one statement in the new
  `crawled_domain` table so two campaigns finding the same company cannot both crawl it; re-crawl after 30 days
- [x] `WebsiteCrawlerTest` (8) against a five-page WireMock fixture site in `src/test/resources/fixtures/website/`,
  `LinkSelectorTest` (8), `CleanTextTest` (6), `WebsiteCrawlServiceTest` (7), `WebsiteCrawlIT` (6)
- [x] Carry-over from S1-03: robots.txt `Crawl-delay` is now applied — the larger of it and our own delay wins,
  capped at `leadlens.http.max-crawl-delay` (3 tests)
- *Decisions:* the crawl is dispatched through a `CrawlDispatcher`, JobRunr in production and inline without a
  background job server, so no deployment silently queues work nothing executes. `leadlens.crawler.enabled` is false
  in the test profile: no automated test may reach a real company website. `crawled_domain` is a new table (docs/07)
  because `raw_document` deduplicates by hash and therefore cannot say when a site was last visited.
**S1-07 — Rule extractors** · deps: S0-02 — all extractors of doc 09 §1, ≥ 30 unit test cases incl. obfuscated emails and multiple managing directors. Ships `plz-de.csv` (PLZ → city → Bundesland), generated from OSM `boundary=postal_code` by `scripts/gen-plz.sh` and committed (ODbL attribution)
- [x] `extraction.rules` (named interface, ADR-0012): phone (libphonenumber → E.164), email, register court + number,
  VAT ID, address, legal form, managing directors — one class per rule, `RuleExtractor` runs them all
- [x] **67 unit tests**, including all nine email obfuscations (`[at]`, `(at)`, `{at}`, `[ät]`, `&#64;`, bare " at ",
  `[dot]`, `(punkt)`, bare " dot "), three managing directors on one line, and names on the lines below the label
- [x] `plz-de.csv`: **8,171 postal codes**, every one with its Bundesland, generated by `scripts/gen-plz.sh`
  (17 Overpass queries, ODbL attribution in the file header)
- *Decisions:* the VAT ID is only accepted when the ISO 7064 checksum holds — nine digits in a text prove nothing,
  and this already rejects what S1-08 would otherwise have to catch. A register **number without a court is
  discarded**, because HRB numbers restart at every Amtsgericht, so a lone number identifies nothing.
  `ManagingDirectorRule` is deliberately strict (two capitalised words, no digits, no email): a false positive here
  is personal data about someone who has nothing to do with the company (docs/12).
- *Known limitation:* only **3,620 of the 8,171** postal codes carry a city name. OSM does not model "postal code X
  belongs to city Y" as data, and the settlement nodes that do carry a `postal_code` are mostly villages, not the
  large cities. It costs nothing today — `AddressRule` reads the city from the page and uses the catalogue to tell a
  postal code from five other digits and to name the Bundesland — but "PLZ → city" is not a lookup to rely on.
**S1-08 — LLM extraction + eval** · deps: S0-07, S1-06, S1-07
- [x] `ExtractedOrganization` via Spring AI structured output, with the hallucination guard of doc 09 §2 in
  `extraction.internal.ExtractionValidator`: a field survives only if the page says it too. Provenance carries the
  line of source text the value stands on
- [x] `src/eval/golden/`: 20 Impressum pages + `expected.json`; `./gradlew extractionEval` prints a field-accuracy table
- [x] Accuracy **99.2 %** on name/address/register with `qwen3.5:2b-q4_K_M` (target 85 %). Per field: legal name,
  postal code, city, register court, register number, VAT id, directors, phones, emails all 20/20; street 19/20
- *Decisions:* `ExtractedOrganization` has **no** evidence field. A quote from the model would have to be checked
  against the text anyway, so the quote is taken from the text instead and therefore cannot be invented. Phones and
  emails come from the rules alone: libphonenumber and the email rule have already read the whole page, so the model
  can only add mistakes there. A crawled page goes to the model only when it is a legal notice, because an about page
  costs the same call and says nothing about who the company is.
- *Deviation:* the twenty pages are **synthetic**, modelled on real layouts. An Impressum names its managing
  directors, and committing twenty real ones to a public repository would publish those people for a purpose they
  never heard of (docs/12). Everything that can be real is: the postal codes exist, the VAT ids pass the checksum,
  and the courts are the ones that keep the register for that town. `src/eval/README.md` records this.
- *Found by the eval:* the Ollama options of doc 09 §2 were never actually set. qwen3.5 is a reasoning model, and
  with thinking on every call took over 136 s and ran into the read timeout, so **every** extraction silently fell
  back to rules only. With `disableThinking()`, `temperature=0` and `num_ctx=8192` a call takes about 10 s.
- *Found by the tests:* ids are assigned by us, so Spring Data treats a new `organization` as existing and **merges**
  it — and merge returns a copy, so every field written after `save` was lost. The legal data reached the database
  only after the managed instance was used.
**S1-09 — Leads list + organization profile UI** · deps: S1-05, S0-03 — table, filters (text, category placeholder, city), profile page with provenance icons (temporary score = 0)
- [x] `GET /api/v1/campaigns/{id}/leads` (cursor pagination, filters `q`, `city`, `status`, `minScore`) and
  `GET /api/v1/organizations/{id}` (locations, contacts, people, aliases, provenance with evidence)
- [x] `lead.internal.LeadCreator` turns every `OrganizationUpserted` into a lead row with score 0, so the list has
  something to show before the scoring of S2-06 exists
- [x] Leads table with a campaign selector and a filter panel; the category column and the score are shown as
  "not yet" rather than hidden, so the page does not change shape when S2-03 and S2-06 fill them
- [x] Organization profile with a **source marker beside every field**: hover gives source, method, date and the line
  of the page the value was read from. That is the answer to "where did you get my data?" that docs/12 requires,
  placed next to the value rather than in a log
- [x] 25 frontend tests (leads list, profile, provenance icon), 10 backend API tests in `LeadsApiIT`
- *Decisions:* the leads list does **two queries instead of a join**. `lead` owns the score and the status,
  `organization` owns the company, and a join would tie the modules to each other's tables; the filter is resolved to
  a set of ids through the new `organization.OrganizationSearch` API. The cursor is opaque base64 of score plus id,
  because the sort key gains fields in S2-06 and a client that parsed it would break.
- *Notes:* `npm run gen:api` needs a JDK, which this machine does not have; the client was generated by running the
  committed generator jar inside the Gradle container. The initial bundle warning budget went from 500 kB to 650 kB:
  an Angular Material shell is about 570 kB raw, 131 kB over the wire, and the old figure predates Material being
  wired into the shell.
**S1-10 — Map view** · deps: S1-09 — Leaflet, OSM tiles, clustering, click marker → profile
- [x] `GET /api/v1/campaigns/{id}/map` returns GeoJSON (RFC 7946, longitude first) with the same filters as the
  leads list, one feature per location that has coordinates, capped at 5,000 points with `truncated` in the response
- [x] Leaflet with `leaflet.markercluster`, OSM tiles, and the attribution on the map itself as the OSMF tile usage
  policy requires — the footer alone is not enough
- [x] A click on a marker opens the organization profile; the table/map toggle keeps the filters, so the two views
  never show different companies
- [x] Markers are `divIcon`s coloured by score. Every lead scores 0 until S2-06, and "not scored" is grey rather
  than the bottom of the scale: grey says we do not know, red would say we looked and it is bad
- [x] 8 new frontend tests (map rendering, attribution, marker click, empty result, colour bands, view toggle) and
  3 backend tests for the GeoJSON shape
- *Decisions:* Leaflet is imported dynamically. It touches `window` at import time, and it is 150 kB that nobody who
  stays on the table should download. The map has no pagination: a map with a page of its points would put the
  companies in the wrong places, so it is capped and says when it cut.
- *Notes:* `allowedCommonJsDependencies` was needed for both Leaflet packages, which still ship UMD. In tests, jsdom
  reports every element as zero-sized and Leaflet then culls every marker as off-screen, so the map spec stubs
  `clientWidth`/`clientHeight`; `fitBounds` is skipped on a zero-sized map in production code for the same reason.
**S1-11 — Keyword expansion** · deps: S0-07, S1-02 — LLM suggestions + approval chips in the wizard; OSM tags only from the catalog
- [x] `POST /api/v1/campaigns/keywords:expand` with prompt `expand-keywords@v1`: ≤ 15 synonyms, ≤ 8 OSM tags, ≤ 5
  negative terms. `extraction.KeywordExpander` drops every tag outside `osm-tag-catalog.json` and records it in
  `llm_call.validation_errors`; seeds, duplicates and terms that are both wanted and excluded are removed. 503 when the
  model is unreachable
- [x] Wizard: **Suggest more** shows the answer as chips; ticked ones are saved as approved, unticked ones as not
  approved (EXPANDED, OSM_TAG, NEGATIVE). A ticked OSM tag satisfies the "at least one tag" rule, so no tag has to be
  typed by hand any more. Without the model the wizard says so and works as before
- [x] 8 unit tests (`KeywordExpanderTest`), 3 integration tests (`KeywordExpansionApiIT`, fake LLM), 3 frontend tests
- *Decisions:* the endpoint is `/campaigns/keywords:expand`, not `/campaigns/{id}/keywords:expand` as docs/10 had it:
  the wizard asks in step 1, before there is a campaign, and creating one early would leave half-finished campaigns
  behind every cancelled wizard. Suggestions are stored when the campaign is, through the existing
  `PUT /campaigns/{id}/keywords`.
- *Decisions:* the catalog belongs to the Overpass connector in `collection`, which depends on `campaign`. Rather than
  reverse that (a cycle), `campaign` declares `OsmTagVocabulary` and `collection` implements it, so the model and the
  query builder trust one list.
**S1-12 — Campaign run trigger** · deps: S1-04, S1-01 — added during Phase 1: docs/10 promises `POST /campaigns/{id}/runs` and the roadmap had no story for it, so nothing could actually start a run
- [x] `POST /api/v1/campaigns/{id}/runs` returns **202** and the run id; the sources are collected in the
  background through `CampaignRunStarted` and the Modulith event registry, so a restart between the click and the
  first query replays the run instead of losing it
- [x] `GET /campaigns/{id}/runs` and `GET /runs/{runId}` with one outcome per source; new `campaign_run` table
  (docs/07), and `source_run.campaign_run_id` links what each source did to the run that asked for it
- [x] `PUT/GET /api/v1/campaigns/{id}/keywords` — saving and approving search terms. The LLM that *proposes* them
  is still S1-11; this is only the half a run cannot do without
- [x] 11 integration tests
- *Decisions:* a run is **refused with 409** when the campaign is not ACTIVE, has no sources, has no approved
  keyword, or is already running. The last one is enforced by a unique partial index rather than a read-then-write,
  because two clicks a millisecond apart would both pass a check. The keyword rule is the important one: an empty
  query would match every named thing in the Bundesland, which is not a lead list but a denial of service against a
  volunteer-run API (docs/08).
- *Decisions:* the trigger lives in `campaign` and the work in `collection`, connected by an event. `collection`
  already depends on `campaign`, so the reverse call would have been a cycle; the event carries only ids and
  `collection` reads the plan back through the new `campaign.CampaignPlans`, keeping one source of truth.
- *Decisions:* sources run one after another. docs/08 allows one Overpass query at a time, and a failing source
  must not stop the others, so a run can finish PARTIAL. A source without a connector yet is recorded as SKIPPED
  rather than silently ignored.
**Release v0.1:** a "warehouse" + NRW campaign run produces a list and a map from OSM + websites.

## Phase 2 — Intelligence (v0.2)
**S2-01 — Jobsuche connector + JOB_POSTING signals** · deps: S1-03, S1-05
- [x] `collection.internal.jobsuche.JobsucheConnector`: one search per approved SEED/EXPANDED term (≤ 10), ≤ 5 pages of
  100, `veroeffentlichtseit=30`, `angebotsart=1`, header `X-API-Key`; postings deduplicated by `refnr`. The host is a
  documented API (ADR-0014); 1 req/s from `PoliteHttpClient`
- [x] `extraction.JobPostingMapper`: employer → organization candidate, workplace → location (`geocode_source=JOBSUCHE`),
  posting → `signal(JOB_POSTING)` with `external_id=refnr`, the posting's title and a link to it. A re-run refreshes the
  signal instead of adding one, and `SignalDetected` is published only for a new signal (scoring listens from S2-06)
- [x] Entity resolution rule 4 of docs/09 §5 (similar name within 200 m), so every posting of the same employer at the
  same site is one company. Concurrent listeners no longer create the same company twice (advisory lock)
- [x] Wizard: Jobsuche can be ticked; the "at least one OSM tag" rule moved to the Sources step and applies only when
  OpenStreetMap is ticked. Profile page: a Signals card, newest first, linked to the posting
- [x] Tests: `JobsucheConnectorTest` (9, WireMock), `JobPostingMapperTest` (7), `JobPostingToOrganizationIT` (6),
  1 new `PoliteHttpClientTest`, 3 new wizard tests and 1 profile test
- *Decisions:* a radius campaign cannot search Jobsuche yet: the API wants a place name, and naming the centre needs the
  reverse geocoding of S2-09. The source fails with that reason instead of searching the wrong area, and the wizard
  disables the checkbox for a radius.
- *Decisions:* staffing agencies are recorded like any employer. S2-02 flags them and keeps their postings from counting
  as intent.
- *Decisions:* the fixtures follow the documented v4 schema (bund.dev); the API itself was not reachable from the cloud
  session that built this, so the first real run on the owner's PC is the check against the live shape.
**S2-02 — Staffing agency detection** · deps: S2-01 — keyword list + LLM flag; excluded from intent signals; ≥ 10 test cases
- [x] `extraction.StaffingAgencyDetector`: whole-word keyword list plus the large agency brands, over the employer name
  and the posting title; denials ("keine Zeitarbeit", "ohne Arbeitnehmerüberlassung") do not count
- [x] LLM flag: `isStaffingAgency` of the Impressum extraction (S1-08) is now stored, but only when the page has a line
  naming the staffing business (docs/09 §2 hallucination guard); an unproven claim goes to `llm_call.validation_errors`
- [x] `organization.is_staffing_agency` (migration), proved like any field (`field_provenance`, method RULE or LLM,
  the matching line as evidence). A flagged employer's postings create no JOB_POSTING signal
- [x] Profile page: a "Staffing agency" note with its source icon
- [x] **42 test cases**: `StaffingAgencyDetectorTest` (17 agency wordings, 11 non-agencies and denials, 3 more), 4 in
  `ImpressumExtractorTest`, 3 in `JobPostingMapperTest`, 2 in `JobPostingToOrganizationIT`, 2 frontend
- *Decisions:* once flagged, an organization stays flagged; a later posting without the wording is still the agency's.
  Taking the flag back is a manual correction (review UI, S2-05), and nothing is deleted meanwhile.
- *Decisions:* no separate LLM call per posting. The search results carry only name and title, which the keyword list
  covers; the model's view comes from the Impressum it already reads.
**S2-03 — Taxonomy + categorization + WZ** · deps: S0-07, S1-02 — propose/edit taxonomy in the wizard, classify job, review queue for unclassified. Ships `wz2008-divisions.json` (88 divisions, code + German + English label, from the Destatis WZ 2008 classification)
- [x] `wz2008-divisions.json`: 88 divisions (01–99), official German short titles and the NACE Rev. 2 English labels
- [x] Taxonomy: `POST /campaigns/taxonomy:propose` (`propose-taxonomy@v1`, 5–10 categories, codes normalized to
  UPPER_SNAKE_CASE, UNCLASSIFIED reserved) and `GET/PUT /campaigns/{id}/taxonomy`. Saving keeps the id of a code that
  stays, so organizations already sorted into it stay sorted
- [x] Wizard: an optional **Categories** step — suggest, edit label and description, add, remove
- [x] Classification (`classify@v1`): codes only from the campaign's list, at most 2, confidence clamped, < 0.5 →
  UNCLASSIFIED; WZ only from the 88 divisions. Orchestrated in `organization` after `OrganizationUpserted`; the
  categories come through the new `campaign.CampaignTaxonomies` API (ADR-0012)
- [x] Review: `GET /review/unclassified` and `PUT /organizations/{id}/categories` (MANUAL); Review page with a
  campaign selector and category picker. Leads table shows the best category; profile shows WZ and categories
- [x] Tests: `WzDivisionsTest`, `TaxonomyProposerTest`, `OrganizationClassifierTest` (unit); `ClassificationIT` (8),
  `TaxonomyApiIT` (6); 2 wizard, 4 review and 1 profile frontend tests
- *Decisions:* only campaigns with a taxonomy are classified, so a campaign without one costs no LLM call per company.
  The WZ division comes with the first classification.
- *Decisions:* a company is classified again only when what the model sees changes (hash of name, description, newest
  job titles and the categories). The Impressum's description therefore improves a guess made from a bare OSM name,
  but an unchanged re-sighting costs nothing.
- *Decisions:* the proposal endpoint is not per campaign, like keyword expansion (S1-11).
**S2-04 — Embeddings + semantic search** · deps: S0-07 — EmbeddingJob, HNSW index, `similarTo` and semantic `q` in the leads API, "similar companies" in the profile
- [x] `EmbeddingJob` (JobRunr, every 5 min, batch 200): text = name + description + category labels + 5 newest job
  titles with the nomic `search_document:` prefix (`extraction.OrganizationEmbedder`); only organizations flagged
  `embedding_stale`, and only a changed text (hash) costs a model call. A model outage stops the batch, nothing is lost
- [x] HNSW index (from the baseline) used by `ORDER BY embedding <=> … LIMIT`; `similarTo` and a hybrid `q` (full text
  or semantically close, `search_query:` prefix) on `GET /campaigns/{id}/leads` and `/map`
- [x] `GET /organizations/{id}/similar`; profile card "Similar companies" with similarity, linked
- [x] `JdbcLlmCallLog` writes in its own transaction: a read-only search could not log its query embedding, a failed
  log insert poisoned the caller's transaction, and a rolled-back pipeline step lost the record of its LLM calls
- [x] Tests: `OrganizationEmbedderTest` (4), `EmbeddingIT` (7), 2 profile tests; all organization/LLM ITs re-run green
- *Decisions:* `similarTo` is appended as the last query parameter, so the generated client's positional arguments
  (`cursor`, `limit`) stay where they were.
- *Decisions:* semantic hits are a filter, not an ordering: the leads list stays sorted by score (S2-06). The similarity
  thresholds are configuration, because what nomic-embed-text scores as "related" shows only on real data.
**S2-05 — Entity resolution complete** · deps: S1-05, S2-04 — rules 3–5, merge operation, review UI; duplicate-rate test on a fixture set
- [x] Rule 3 (same phone + name ≥ 0.5, service numbers excluded) in `OrganizationResolver`; rule 5 (name ≥ 0.7 + same
  city, or embedding ≥ 0.92) proposes pairs into `merge_candidate` (new migration) after each sighting and embedding
- [x] `MergeService`: older ID survives, `merged_into`, children moved, name by source priority with the loser as
  alias, gaps filled; `OrganizationsMerged` → `LeadMerger` merges the leads; old profile links show the survivor
- [x] Review page "Possible duplicates": both sides next to each other, reason, Merge / Keep apart;
  `GET /review/merge-candidates`, `POST …/{id}:merge|:reject`
- [x] Duplicate-rate test on a 16-sighting / 10-company fixture (`DuplicateRateIT`): no false merge, 20 % automatic
  duplicates, exactly the right pairs in the queue, one organization per company after review
- [x] Tests: `OrganizationResolverTest` (9), `MergeIT` (4), `DuplicateRateIT` (1), 4 review page tests; the
  organization, lead and campaign-run ITs re-run green
- *Decisions:* a decided pair is never proposed again, whatever happens later: "keep apart" has to stick, or the
  reviewer sees the same pair after every sighting. A later merge of either side drops its open pairs; the survivor's
  next sighting or embedding proposes what still applies.
- *Decisions:* only the name is decided by source priority on a merge; other fields fill gaps. Overwriting a register
  entry or VAT ID is a correction for a person (S3-01), and nothing is lost: the merged record keeps its values.
- *Decisions:* `LeadCreator` asks `OrganizationSearch.current(id)`, so a sighting handled after its organization was
  merged away creates no orphan lead.
- *Not in this story:* taking back a staffing-agency flag (S2-02 pointed it here). It is a field correction, not a
  duplicate decision, and belongs with the manual corrections of `PATCH /organizations/{id}` (S3-01).
**S2-06 — Scoring** · deps: S2-01, S2-03 — per doc 09 §7, breakdown tooltip, nightly rescoring
- [x] `ScoreModel` per doc 09 §7 (fit 0–60 + intent 0–40, six components), per-campaign weights from
  `campaign.scoring_weights` as component maxima, capped at 100; `score_breakdown` holds every component with a reason
- [x] Scored on `OrganizationUpserted`, `SignalDetected` and the new `OrganizationClassified`, and after a merge;
  `LeadScored` → `lead` stores it (creating the lead if the score is first, never overwriting a newer score)
- [x] Nightly `RescoringJob` (JobRunr, 02:40) for every lead of every ACTIVE campaign
- [x] Leads table: `app-score-badge` coloured by band, tooltip with one line per component; "–" for not scored yet;
  `scoreBreakdown` on the leads API; `minScore` filter is now meaningful
- [x] Tests: `ScoreModelTest` (23), `ScoringIT` (4: pipeline → explained score, posting adds intent and ages out at
  night, weights, 25 km buffer), score badge (3) and leads table (2) tests; organization/lead/campaign ITs re-run green
- *Decisions:* the facts cross module lines through two new read APIs, `organization.OrganizationFacts` and
  `campaign.CampaignScoring`; the region polygon never leaves `campaign`, which answers "inside / near / outside".
- *Decisions:* the nightly job lives in `lead`, which owns the list of leads, and asks `scoring.LeadScorer`;
  `scoring` does not depend on `lead`, so the dependency stays one-way.
- *Not in this story:* editing weights in the UI (the JSON column is read; an editor fits the campaign settings),
  a size target per campaign, and a "disqualified category" flag in the taxonomy. None exists in the schema yet.
**S2-07 — Dashboard** · deps: S2-06 — KPIs and charts per doc 11
- [x] `GET /campaigns/{id}/stats` (`lead.internal.LeadStatsService`): one read-only snapshot, so tiles and charts agree
- [x] Dashboard page per campaign: 4 KPI tiles (leads total, new 7d, qualified, avg score), leads by status (bars in
  pipeline order, value at the tip), new leads per day (30 days, line with hover tooltip, "Show as table"), last 5 runs
  with stored/fetched per source (existing runs API)
- [x] Tests: `CampaignStatsIT` (4), dashboard page (7) and axis (1) tests; lint, test, build green; screenshots checked
  in light, dark and phone width
- *Decisions:* no chart library. Two single-series charts are plain SVG/HTML on Material tokens (so dark mode follows
  the theme), which keeps CLAUDE.md's "Angular Material only" and adds no dependency.
- *Decisions:* "qualified" counts QUALIFIED, CONTACTED and WON: a lead that was contacted was qualified first, and a
  tile that dropped it at the next status change would shrink as the sales work succeeds. Days are counted in
  Europe/Berlin; the average score ignores leads not scored yet rather than counting them as 0.
**S2-08 — Scheduling** · deps: S1-01 — per-campaign cron as JobRunr recurring job; run history UI
- [x] `CampaignScheduler`: one JobRunr recurring job `campaign-run-<id>` per scheduled ACTIVE campaign, in Europe/Berlin;
  updated after the campaign's transaction commits (create, PATCH, archive), removed when paused/archived/cleared,
  and re-synchronised from the table at every start
- [x] `ScheduledCampaignRunJob` starts the same run as "Run now" with `triggered_by = schedule`; a run that cannot
  start (still running, no approved keyword, not ACTIVE) is logged and skipped, never retried
- [x] Cron validated with JobRunr's own parser (5 fields, or 6 with seconds), at most hourly; `nextRunAt` on the
  campaign view
- [x] UI: schedule choice in the wizard's review step (presets + custom cron), a "Schedule" column with the next run,
  a schedule dialog and a run history dialog (started by, duration, status, stored/fetched and error per source)
- [x] Tests: `CampaignSchedulesTest` (13, incl. the October clock change), `CampaignScheduleIT` (7), campaigns page (4),
  wizard (2) and preset (2) tests; `CampaignApiIT`, `CampaignRunApiIT` re-run green
- *Decisions:* at most one run an hour per campaign. A run queries a whole region at Overpass and the Jobsuche API;
  more often buys nothing (a region does not change by the minute) and spends their fair-use budget (docs/08).
- *Decisions:* German time rather than UTC, so "02:00" stays 02:00 across summer time. The old Spring-cron check
  (six fields only) was replaced by JobRunr's parser, because JobRunr is what runs it; six-field values stay valid.
**S2-09 — Geocoding** · deps: S1-03 — Nominatim at 1 rps, only for locations without geom
- [x] `shared.geo.Geocoder` (Nominatim, structured search + reverse) through `PoliteHttpClient` at 1 req/s, every answer
  cached in `geocode_cache` (new migration), misses included; a Nominatim failure caches nothing
- [x] `GeocodingJob` (every 15 min, batch 100): only locations without `geom`, only with a postal code or city, only of
  unmerged organizations; `geocode_source = NOMINATIM`; misses retried after 90 days (`location.geocode_attempted_at`)
- [x] Jobsuche for RADIUS campaigns: the centre is named by reverse geocoding and searched with `umkreis`; the wizard
  offers Jobsuche for a radius again (the S2-01 restriction is gone)
- [x] Tests: `NominatimGeocoderTest` (8, WireMock), 3 new `JobsucheConnectorTest` cases, `GeocodingIT` (6); wizard test
  updated. Also fixed an unhandled `NG0101` in the S2-08 campaigns test, which made `npm test` exit non-zero although
  every test passed
- *Decisions:* the geocoder lives in `shared` (open module), not in `organization`: the Jobsuche connector in
  `collection` needs the reverse lookup too, and one cache and one rate limit for Nominatim is the point.
- *Decisions:* a new point does not trigger rescoring or entity resolution on its own; the nightly rescoring picks up
  the region points, and the next sighting of the company uses the point for rule 4.
**S2-10 — CSV import** · deps: S1-05 — upload, column mapping UI, source label, runs through the same pipeline
- [x] `POST /imports/csv` (multipart, ≤ 10 MB / 50,000 rows), `GET /imports/{id}`, `GET /campaigns/{id}/imports`;
  `csv_import` table (new migration); UTF-8/Windows-1252 and `;`/`,`/tab detected; Apache Commons CSV
- [x] Every row with a name → `raw_document` (source CSV) → `extraction.CsvRowMapper` → the same `upsert` as OSM, so
  entity resolution, website crawl, classification and scoring apply; re-uploading a list stores nothing again
- [x] Import page: campaign, source label, file; browser-side preview with suggested column mapping and the first rows
  as they will be read; result (new / already imported / skipped, first problems) and earlier imports
- [x] Tests: `CsvRowMapperTest` (9), `CsvImportServiceTest` (6), `CsvImportIT` (6: Excel file end to end, re-import,
  missing column, missing name mapping, unknown campaign, get/list), preview (6) and page (5) tests
- *Decisions:* the rows run through the existing pipeline instead of a separate import path: one set of rules for
  duplicates, provenance and scoring, and a CSV company is indistinguishable from an OSM one except by its source.
- *Decisions:* the file is parsed in one transaction and the rows are processed afterwards by the listeners; an
  import either happens entirely or not at all, and the operator sees at once how many rows were taken.
- *Decisions:* person names from CSV columns are not imported (docs/12: people only from an Impressum, with a role);
  a CSV may carry business emails and phones, which go to the company's contact points.
**Release v0.2**

## Phase 3 — Product (v1.0)
**S3-01 — Lead status + activities**
- [x] `PATCH /leads/{id}` (status, logged as a `STATUS_CHANGE` activity "NEW → QUALIFIED" with its author, row-locked
  so two changes at once cannot log the same "from"), `POST`/`GET /leads/{id}/activities` (NOTE, CALL, MEETING, ≤ 4000
  characters; newest first), `GET /organizations/{id}/leads`; migration adds `lead_activity.created_by`
- [x] Profile: "Sales" panel on top — the lead per campaign with score badge and status dropdown, a note/call/meeting
  form, the history with author and time. Leads table: status as a chip (`shared/ui/status-chip`)
- [x] Tests: `LeadActivityServiceTest` (5), `LeadActivityIT` (6), sales panel (4) and status chip (4) tests
- *Decisions:* any status can follow any other: people correct mistakes, and a strict state machine would force them
  through fake steps. The history keeps every move, so nothing is hidden by allowing it.
- *Not in this story:* manual corrections of company fields (`PATCH /organizations/{id}`, source MANUAL, incl. taking
  back a staffing-agency flag — S2-02 and S2-05 pointed here), bulk status in the leads table, and the EXPORT activity
  (S3-02). The first is a story of its own: it touches source priority and provenance, not the sales pipeline.

**S3-02 — CSV export (with suppression)**
- [x] `GET /campaigns/{id}/leads.csv` with the leads list's filters; Excel-ready (UTF-8 BOM, `;`, CRLF); ≤ 20,000 rows;
  company, address, website, phones, emails, contact persons with role, register, category, score, status, first
  seen, sources (the attribution per row)
- [x] Suppression applied through the new `compliance.Suppressions` read API (hashed, normalised keys): companies by
  domain or register entry left out, single emails, phones and persons removed; counts in `X-LeadLens-Rows` /
  `X-LeadLens-Suppressed`; an `EXPORT` activity per exported lead
- [x] CSV injection guard; phone numbers written as "+49 2151 555123" so spreadsheets keep them as text
- [x] Leads page: "Export CSV" button with the current filters and a note on what the suppression list kept out
- [x] Tests: `SuppressionKeysTest` (9), `LeadExportServiceTest` (9), `LeadExportIT` (4), 1 leads page test
- *Decisions:* the read side of the suppression list lives in `compliance` now, so S3-03 only adds writing it; the
  hash is of `kind:value`, so one value cannot suppress another kind by accident.
- *Decisions:* a person is suppressed per company (name + organization id): the same name elsewhere is someone else.

**S3-03 — Suppression list**
- [x] `GET/POST/DELETE /compliance/suppressions`: per-kind validation (email, phone ≥ 6 digits with local numbers read
  as +49, domain, register `court|number`, person needs an organization), 409 for a duplicate, audited add and remove;
  migration adds `suppression_entry.hint` (masked value) and `created_by`
- [x] Applied in the pipeline: a suppressed company (domain, website host or register entry) is not collected; a
  suppressed email, phone or person is not stored. The export also checks the website host
- [x] Settings page: the list (kind, masked entry, reason, author, date), an add form, removal with a second click
- [x] Tests: `SuppressionKeysTest` (14), `SuppressionIT` (6), 7 settings page tests
- *Decisions:* the list never shows the value, only a hint: the list of people who objected must not become a list of
  their contact data. Adding an entry keeps existing data (deletion is S3-05's subject request); the UI offers the four
  kinds an operator types in, "person at a company" needs an organization and comes with S3-05.
- *Found on the way:* a domain entry missed companies whose website has no registrable domain (e.g. `.example`), so both
  the pipeline and the export now also compare the website's host.

**S3-04 — Retention job**
- [x] The retention rules of docs/07 as one `RetentionTask` per rule, each in the module that owns the table: raw
  document content (90 days, not while `PENDING`), unconfirmed persons without lead activity (12 months), job posting
  signals (18 months), the LLM call log (180 days); periods in `leadlens.retention.*`
- [x] `compliance.RetentionJob` daily at 03:30 runs them all; a failing rule is logged and named but does not stop the
  others; one `RETENTION_RUN` audit event with the counts per rule
- [x] Tests: `RetentionServiceTest` (3), `RetentionIT` (6)
- *Decisions:* the interface lives in `shared`, so `compliance` reaches every module without depending on it
  (`organization` and `lead` already depend on `compliance`, `extraction` is a leaf). `clean_text` is emptied with
  `content`: it is the same page as text. An `EXPORT` activity does not keep a person alive, only real work on the lead.

**S3-05 — Subject requests (export/delete)**
- [x] `POST /compliance/subject-requests` (EXPORT | DELETE) over every module holding personal data, through
  `shared.subject.PersonalDataHolder`: persons with contacts and sources (organization), lead notes mentioning them
  (lead), stored pages (collection)
- [x] DELETE: person, personal contacts, provenance naming them and the email address deleted; notes redacted; pages
  emptied; name suppressed at every company found, email suppressed; one transaction; audited with counts only
- [x] Settings: find by name and optional email, download the answer as JSON, delete per company or by email with a
  second click
- [x] Tests: `SubjectRequestServiceTest` (4), `SubjectRequestIT` (5), 6 subject request UI tests
- *Decisions:* erasure by name needs the company, because the same name elsewhere is someone else; access by name
  shows all namesakes so the operator can pick. Notes are redacted, not deleted. The request itself is not logged with
  the name. Holders run in `@Order`: lead notes and pages find their rows through the person, so `organization`,
  which deletes it, runs last.

**S3-06 — Observability** (Prometheus/Grafana profile, dashboard JSON committed in `infra/observability/`, custom metrics)
- [x] `/actuator/prometheus` readable with the bearer token `LEADLENS_METRICS_TOKEN` or a logged-in session (S0-05's
  open point); constant-time comparison; the compose Prometheus sends the token from `.env`
- [x] Custom metrics: `leadlens_documents_total{source}`, `leadlens_leads{campaign,status}`,
  `leadlens_llm_latency_seconds{purpose,model,outcome}`, `leadlens_retention_rows_total{rule}` and failures; JobRunr's
  job and server metrics switched on
- [x] Grafana provisioned with the Prometheus data source and the committed dashboard
  `infra/observability/grafana/dashboards/leadlens.json` (pipeline, local LLM, outbound HTTP, jobs, retention, API, JVM)
- [x] Tests: `ObservabilityIT` (4: no credentials, wrong token, session, token with the custom metrics),
  `ObservabilityDashboardTest` (2), `JdbcLlmCallLogTest` (1), `RetentionServiceTest` extended
- *Decisions:* leads are a gauge read from the database once a minute (`@Scheduled`), not a counter: leads change
  status, merge and go away with their campaign. The LLM timer sits in `JdbcLlmCallLog`, which every call passes, so
  metrics and the `llm_call` table cannot disagree. Metrics are not public: host names in the HTTP metrics say which
  companies are researched.
- *Found on the way:* `.env.example` carried a plaintext admin password and a hash line (commit 116a9ed); both removed.

**S3-07 — Containerised app + e2e** (bootBuildImage, nginx image, GHCR push, Playwright flows, fake LLM profile)
- [x] Backend image with `bootBuildImage` (Paketo, `BP_JVM_VERSION=25`); frontend image `frontend/Dockerfile` (Node
  build stage, nginx runtime with a template for the backend URL, SPA fallback, `/api` + health proxy, immutable
  caching for hashed bundles, security headers); `images` job pushes both to GHCR from `main`
- [x] `infra/docker-compose.e2e.yml`: fake LLM, crawling and geocoding off, login from `E2E_ADMIN_PASSWORD_HASH`;
  the frontend's health check goes through nginx to the backend, so `up --wait` waits for the whole app
- [x] Playwright flows (`frontend/e2e`): login redirect and shell; campaign wizard → CSV import into it → leads appear
  (pipeline with the fake LLM) → qualify, note a call → CSV export with the new status; suppress and release a domain;
  subject request for an unknown person
- [x] CI `e2e` job on every PR, nightly and on demand: builds the images, starts the stack, runs Playwright, uploads
  report and container logs on failure
- *Verified locally* against the real images in compose (7/7), except the Postgres image, whose Debian packages the
  cloud session cannot fetch; CI builds it.
- *Decisions:* e2e runs on PRs too, not only nightly: it is the only test of nginx, the images and the whole pipeline
  together, and a nightly failure is found a day late. Leads come from a CSV import, not an OpenStreetMap run, so the
  flows need no network.
- *Found on the way:* the leads page applies a new campaign only with *Apply*, which surprised the test as it would a
  user; and the export's Sources column says "CSV import", not the list's label. Both left for a later story.

**S3-08 — Legal templates** (`docs/legal/lia.md`, `art14-notice.md`, `ropa.md`)
- [x] `docs/legal/lia.md`: purpose, necessity and balancing test for Art. 6(1)(f), with the safeguards as built
  (provenance, suppression, subject requests, retention, no bulk email, local processing) and a sign-off block
- [x] `docs/legal/art14-notice.md`: German short text for the first letter/call and the full Art. 14 notice (sources,
  retention as implemented, Art. 21 objection highlighted, no Art. 22 decision), with an English mapping to the code
- [x] `docs/legal/ropa.md`: Art. 30(1) record for prospecting and for operating the system, with Art. 32 measures
- [x] `docs/legal/README.md` (index, "templates, not legal advice"); docs/12 links them
- *Decisions:* the texts state only what LeadLens does as built (periods from docs/07, sources from docs/08), so a
  reviewer checks facts, not intentions; the person-facing text is German, the operator's notes English.

**S3-09 — Wikidata connector**
- [x] `WIKIDATA` source: `WikidataConnector` sends one SPARQL query per run (region by ISO code or radius, search
  terms against industry and name, dissolved companies left out); one raw document per item keyed by its Q-id;
  `query.wikidata.org` as a documented API host (ADR-0014) with a 2 s host delay
- [x] `WikidataEntityMapper` (no LLM): name, website/domain, headquarters, own coordinates, legal form abbreviated,
  employees as size band, industries as description, the item id as evidence; the website is then crawled as usual
- [x] Source priority WEBSITE > PLACES > WIKIDATA > OSM; export attribution "Wikidata (CC0)"; wizard option and
  provenance icon; docs/08 §7, Art. 14 notice and RoPA list the source
- [x] Tests: `WikidataQueryBuilderTest` (6), `WikidataConnectorTest` (3, WireMock), `WikidataEntityMapperTest` (16),
  `SourcePriorityTest` extended, `WikidataToOrganizationIT` (2: row to organization with lead; the same company from
  OSM merges by domain and keeps Wikidata's name), 1 wizard test
- *Verified:* both generated queries parse as SPARQL 1.1 (rdflib) and the region query returns the expected rows on
  a small local graph (match by industry or name, German label preferred, dissolved and out-of-region companies left
  out). *Not verified:* against the live service, which the cloud session's network policy blocks; the first real run
  should be watched for the 60 s limit on a large Bundesland.
- *Decisions:* the query starts from the region's places, not from all businesses, to stay inside 60 s. Only the
  company's own coordinates are used. Wikidata ranks below the Impressum and Places: curated, but the common name.

**S3-10 — Google Places connector (optional, place_id only)**
- [x] `PlacesConnector`: Text Search (New) with the field mask `places.id,places.websiteUri,nextPageToken`, term in the
  Bundesland or biased around the centre (≤ 50 km), up to 3 pages per term, at most `max-requests` (30) per run; off
  without `GOOGLE_PLACES_API_KEY` (the source fails with that message, no request is sent)
- [x] Only the place id is stored (raw document `{"placeId"}`); the website goes straight to our crawler, and the
  organization comes from the Impressum (ADR-0008). `WebsiteCrawls.enqueue` accepts a crawl without an organization
  for this. `PoliteHttpClient.post` with headers; `places.googleapis.com` as a documented API host
- [x] Wizard: Places selectable ("optional: needs an API key, finds company websites")
- [x] Tests: `PlacesConnectorTest` (7, WireMock: stored content is the id only, website crawled, headers and field mask,
  paging, budget, radius cap, no key means no request, an API error does not echo the key), 1 wizard test updated
- *Decisions:* the Bundesland names moved to `collection.internal.GermanStates`, shared with Jobsuche. Places adds
  nothing for a place without a website: storing its name or address would break ADR-0008.
- *Found on the way:* `campaigns.spec.ts` "changes the schedule" raced under load: "Manual only" is also the closing
  dialog's value, so the test now waits for the notice itself.

**S3-11 — German UI translation**
- [x] Every UI text marked (`i18n` / `$localize`, ICU plurals instead of `=== 1 ?` ternaries); 331 messages in
  `src/locale/messages.json`, all translated in `public/i18n/de.json`
- [x] Runtime loading (`@angular/localize` `loadTranslations` before bootstrap, `LOCALE_ID` and German locale data):
  one build and one image for both languages; German browser → German UI, language menu in the toolbar remembers the
  choice
- [x] `npm run i18n:check` (every id translated, same placeholders, nothing unused) and a stale-extraction check in CI
- [x] Tests: 3 locale unit tests; e2e `language.spec.ts` (German browser sees the German login and shell; the menu
  switches to English and keeps it); all other unit and e2e tests unchanged in English
- *Decisions:* runtime translations rather than one build per locale: the containerised app stays one nginx image and
  the e2e tests keep testing the English source, while a German browser gets German. Accessible names built from data
  (e.g. "Run Warehouse NRW") are `$localize` in the component, because jsdom does not reflect interpolated ARIA
  attributes. Backend messages and the map tiles' OSM attribution stay English.

**S3-12 — Portfolio polish** (README screenshots/GIF, architecture diagram, blog-style write-up in `docs/case-study.md`)
- [x] README: a tour GIF, four screenshots, the v1.0 feature list, an architecture diagram (Mermaid), links to the case
  study and the legal templates
- [x] `docs/case-study.md`: problem, constraints, architecture, the decisions that shaped it, how it was built, what
  went wrong and what it taught
- [x] `scripts/demo-data.sql`: a fictional dataset (24 companies in NRW with categories, scores, statuses, job
  postings and runs) the screenshots are taken from, loadable into a development database
- *Found on the way:* icons rendered as their ligature names, because the page loaded the Material Symbols font while
  `mat-icon` used the Material Icons class; and the fonts came from Google's CDN, which transfers visitors' IP
  addresses to Google (a GDPR issue in Germany, LG München I 2022). Roboto and Material Symbols are now self-hosted
  (`@fontsource/roboto`, `material-symbols`) and the icon font class is set at startup. docs/02 named the run event
  `CampaignRunRequested`; it is `CampaignRunStarted`.
**S3-13 — Exclusion terms and renewable power plants** · added after v1.0 while setting up the first real campaigns: a renewable-energy search found tanning studios and could not see a single wind farm
- [x] Approved NEGATIVE keywords are applied: Overpass adds `["name"!~"…",i]` to every statement, Jobsuche drops
  postings whose title, occupation or employer contains one (its API has no "not"). They were stored since S1-11 and
  used nowhere
- [x] `plant:source=solar|wind|biogas|biomass|hydro` in the catalog, with `plant:source` as a primary key. A park is
  found for its `operator`, which becomes the organization; the park becomes one of its locations, and unnamed parks
  with an operator are kept
- [x] An operator that is not recognisably an organization is skipped (docs/12): small parks are often run by a
  farmer under their own name
- [x] Entity resolution rule 4b: a site operator merges by exact normalised name when exactly one organization has
  it, so one operator's parks become one company; two firms of the same name (§ 30 HGB) are not guessed between
- [x] 21 new unit tests: query builder (3), catalog (1), power plant mapping (11), run context (4), Jobsuche (2), plus two
  integration tests for rule 4b
**S3-14 — The first NRW runs reached neither source** · added after the first real runs failed: OSM answered 429 and
then "the server is probably too busy", Jobsuche answered 403 for every term
- [x] Jobsuche v4 was withdrawn and answers `403 No match found for request`; the connector speaks v6, whose fields
  are all renamed (`ergebnisliste`, `referenznummer`, `firma`, `stellenangebotsTitel`, `hauptberuf`,
  `stellenlokationen[].adresse`, `datumErsteVeroeffentlichung`)
- [x] Raw documents collected while the app spoke v4 are still read: every renamed field falls back to its old name
- [x] Overpass asks one query per statement instead of one union: the public instance refuses a union over a
  Bundesland while answering each statement on its own
- [x] A refused query costs only its own tag; the source fails only when every query failed, and an error delivered as
  HTTP 200 (HTML page or `remark`) is recognised instead of read as an empty result
- [x] `/api/status` of the same instance is asked before every query and the announced slot wait is honoured, capped
  by `leadlens.overpass.max-slot-wait`; a retry without `Retry-After` now waits at least the configured host delay
- [x] Overpass queries are serialised app-wide: two campaigns at once kept taking each other's slots, so both only
  collected 429 and 504
- [x] A TLS-inspecting antivirus (Avast Web Shield) re-signs every HTTPS connection on the owner's machine, which the
  JDK rejects; `scripts/dev.sh` passes `.dev/truststore.jks` to the backend when the file exists and documents how to
  build it
- [x] Runs left RUNNING by a restart are marked FAILED at startup: the unique partial index refused every new run of
  that campaign with 409, and the dashboard showed a run that would never finish (same for `source_run`)
- [x] 13 new unit tests: slot status (7), connector (3), query builder (1), Jobsuche mapper (2), plus 3 integration
  tests for the interrupted-run recovery
**S3-15 — The pipeline blocked itself** · added after the first real runs: the UI answered 500 and one campaign showed
no leads at all while its documents were sitting in the database
- [x] Reading a legal notice with the local model takes about a minute, and it happened inside the async listener's
  transaction: eight of those held eight pooled connections, so web requests got "Failed to obtain JDBC Connection"
  and every other listener — lead creation, classification, scoring — waited behind them in the same queue
- [x] The reading is a JobRunr job now (`WebsiteExtractionJob`), with the concurrency of 1 docs/02 asks for, and the
  listener commits at once
- [x] The connection pool is 20 by default (`LEADLENS_DB_POOL_SIZE`) and the job workers 8 (`LEADLENS_JOB_WORKERS`)
- [x] An Impressum that writes "Deutschland" no longer loses the whole company: `location.country_code` is `char(2)`,
  so a country name is turned into its code (also Germany, DEU, Österreich, Schweiz, …)
- [x] 17 new unit tests for the country code
**S3-16 — Seeing the whole system** · added on the owner's request: the dashboard could only ever show one campaign,
there was no way to edit or archive a campaign, and the work after a run was invisible
- [x] `GET /stats` and `GET /runs`: the dashboard opens on every campaign at once and narrows to one when picked
- [x] `GET /system/work`: what the workers are doing, what is queued, and how many collected records still wait. The
  dashboard polls it every 5 s and names each kind of work in German — this is the answer to "the run says SUCCEEDED,
  so why do the leads keep trickling in?"
- [x] The campaign list can edit a campaign (name, description, sources, active/paused) and archive it after a second
  click; the leads, notes and provenance stay
- [x] 8 new frontend tests, 6 new integration tests
**S3-17 — The screens the owner actually works in** · five things asked for after using the product: the campaign
edit dialog did not say what was being searched for, statuses were plain words, the lists had a "load more" button,
the lead filters were three fields and the map came up empty, and the review page was a wall of cards
- [x] The edit dialog shows and changes a campaign's search parameters: region, search terms (the model's suggestions
  among them), OSM tags, excluded words — typed freely, which the wizard never allowed — and its categories
- [x] One `app-status-chip` for every status in the product, coloured by meaning (in progress, good, needs attention,
  failed, closed), used on the campaign list and the dashboard's run table
- [x] One `app-pager` and one `CursorPages` for every list: page size, forwards, backwards, and which rows are shown.
  "Load more" is gone. The campaign list can also show archived campaigns again
- [x] Lead filters: status, the campaign's categories, minimum score and "only with a signal", the last two of which
  the API had promised in docs/10 but never implemented
- [x] The map: the leads page opened on the *oldest* campaign, which in practice was an abandoned one with no leads —
  hence the empty map. It opens on the newest now, says how many locations are drawn, names the company on hover and
  explains itself when a campaign really has no coordinates yet
- [x] The review page is two tabs with the open count: the categorisation queue as a searchable table, and each
  possible duplicate compared field by field with the agreeing rows marked
- [x] 22 new frontend tests (pager 7, edit dialog 3, leads 1, review 2, status chip 7, plus the reworked ones)
**S3-18 — Correcting a company by hand** · asked for after working with real profiles: the sources are often almost
right, and there was no way to say so
- [x] `PATCH /organizations/{id}` for the fields a person can judge, including unflagging a staffing agency, which
  S2-02 had already declared a manual decision without giving anyone the button
- [x] An empty string clears a value the sources got wrong; a field that is not sent keeps its provenance
- [x] Contact points can be added and removed — this is how the website no source found gets in — and so can addresses,
  which the geocoding job then puts on the map
- [x] Every correction is written to the provenance trail as MANUAL, and a later crawl no longer overwrites it: a
  renamed company keeps the crawler's name as an alias instead of arguing with the person
- [x] 12 integration tests and 9 frontend tests
**S3-19 — Why the Baden-Wurttemberg run came back empty** · reported as "OSM 0/0, JOBSUCHE 0/773, WIKIDATA 0/0", and
three different things were behind those three numbers
- [x] OSM: the name-regex statements over a Bundesland are refused by the public instance (measured: 504
  `Dispatcher_Client::request_read_and_idx::timeout` for four of five primary keys, 110 s for the fifth). They are now
  asked only of a radius; an admin area gets the approved tags, and the search terms are left to the sources that can
  search text
- [x] The client read timeout per host must outlast the timeout we ask that host for (`host-read-timeout`, Overpass
  180 s against `[timeout:120]`). Abandoning a query the instance is still computing is what filled all four of our
  slots with dead work and turned the run into `HttpConnectTimeoutException`
- [x] A 504 is retried, but never sooner than the host's own delay. Measured over an hour, the same statement answered
  200 in 23 s, 200 in 18 s and 504 in 12 s with every slot free: the dispatcher timeout says "contended just now", not
  "this query is impossible"
- [x] `overpass-api.de` is two servers (`lambert`, 4 slots; `gall`, 2 slots) with separate budgets. The connector now
  sends each query to the server whose `/api/status` it just read, instead of to whichever one the next connection
  reaches — and only when that host is already an ADR-0014 API host
- [x] The Overpass connector stops after two refusals in a row instead of grinding through the rest and making it worse
- [x] Wikidata: the industry (P452) was required, so a company could never be found by its name alone — 4,672 of the
  6,301 companies Wikidata puts in Baden-Wurttemberg were unreachable. It is OPTIONAL now. "0 of 0" for that campaign is
  still the right answer: "Business Central" and "Navision" are product names Wikidata does not model
- [x] JOBSUCHE "0/773" was never a failure — it means 773 job postings were fetched and all 773 were already known. The
  dashboard says "0 new of 773 fetched" now
- [x] 2 new unit tests, and the five source tests follow the new per-host timeout

**S3-20 — When a lead turned up** · asked for after the campaign started producing leads in batches: the list had no
way to ask about a day
- [x] `seenFrom` and `seenTo` on the leads list, the map and the CSV export, as calendar days in Europe/Berlin — the
  same zone the dashboard's chart counts in, so "30 September" means the same day on both screens
- [x] Both ends inclusive. One exact day is the same day at both ends, so there is one code path and not two; one side
  alone is an open-ended range; `seenFrom` after `seenTo` is a 400 with a message that says why
- [x] The filter panel asks it as "any time", "on one day" or "between two days", with native date inputs — no date
  adapter, no locale parsing, and the browser's own picker. A backwards range is refused in the panel
- [x] 4 integration tests and 4 frontend tests

**S3-21 — Page numbers, and how many there are** · asked for because the lists only walked one page at a time and
never said how big the result was
- [x] The campaigns and leads lists page by `?page=` instead of `?cursor=`, and the response carries
  `{items, page, pageSize, total, totalPages}`. A keyset cursor cannot count what it has not walked and cannot jump,
  so it was the wrong shape for a list with page numbers; the price is the one OFFSET always pays, a row that can be
  skipped or repeated when the data changes between two page loads
- [x] `app-pager` shows the total, every page as a button with the first and last always reachable and a gap for the
  jumps in between, a box to jump to a page by number, and the page size. Out-of-range numbers are pulled into range
  rather than refused: the number comes from a text field
- [x] Every list shows the pager above and below the table, so a long table needs no scrolling to change page
- [x] `CursorPages` became `ListPages`; the review queue and the duplicates list, which the page slices itself, use
  the same component by passing their own totals
- [x] 6 integration tests, 23 frontend tests

**S3-22 — A React frontend next to the Angular one** · asked for to compare the two on this application before
deciding which one to continue with (ADR-0015, which supersedes nothing yet: ADR-0005 stands until the trial ends)
- [x] `frontend-react/`: a separate project (React 19, Vite, shadcn/ui on Radix + Tailwind, TanStack Query, React
  Router) with every screen of `frontend/`: login, shell with language menu, dashboard, campaigns with the wizard and
  the edit, schedule and run-history dialogs, leads with table, map and CSV export, the organization profile with the
  sales panel and corrections, review, CSV import, settings with the suppression list and subject requests
- [x] Only the contract is shared: the client is typed from `api/openapi.yaml` (`npm run gen:api`,
  `openapi-typescript` + `openapi-fetch`), so a URL that is not in the contract does not compile
- [x] German and English from one build, as in the Angular app; the English text is the key, 415 of the 441
  translations were taken over from `frontend/public/i18n/de.json`, and `npm run i18n:check` fails on a missing one
- [x] Both run side by side against one backend: Angular on 4200, React on 5173
- [x] The Playwright flows moved from `frontend/e2e` to the top-level `e2e/` and run against either frontend
  (`E2E_FRONTEND=angular|react`). All 9 pass against both, locally, against a backend with the fake LLM. One selector
  was fixed on the way: `getByRole('button', { name: 'Add' })` on the profile also matches "Add address" and
  "Remove the address in …" since S3-18, so the note's button is now looked for in its own form
- [x] `frontend-react/Dockerfile` (same nginx template as `frontend/`), `LEADLENS_FRONTEND_IMAGE` in compose to pick
  the image, a `frontend-react` CI job, the React image in `images`, and `e2e` as a matrix over both frontends
- [x] 72 unit tests (Vitest + Testing Library)
- [ ] Decide: an ADR that either supersedes ADR-0005 (React stays, `frontend/` is deleted, `frontend-react/` becomes
  `frontend/`) or confirms it (`frontend-react/` is deleted). No feature work before that
- *Not verified locally:* the React Docker image was not built on the development machine (its base images were not
  there); the CI `e2e (react)` job is its first build. The map was checked without markers, because the e2e backend
  runs with geocoding off

**S3-23 — When a campaign last ran, and which one is running** · asked for because the campaign list said what
exists but not what happened: the last run was two clicks away in the history dialog, and a running campaign looked
like every other row
- [x] `CampaignView` carries `lastRunAt`, `lastRunFinishedAt` and `lastRunStatus` (null when it never ran). The list
  reads the newest run of every campaign on the page in one query (`distinct on (campaign_id)`), not one per row
- [x] React campaigns page: a "Last run" column with the start and the status chip, "Never run" otherwise. A running
  campaign is marked with a coloured row and a spinner badge "Running since 13:43", its Run button is disabled, and
  the list asks again every 5 s while anything is running, so the row changes by itself when the run ends
- [x] Long campaign names wrap, so the extra column does not push the row actions out of the window
- [x] The Angular campaigns page shows the same column, row mark and refresh; `ListPages.refresh()` reads the page on
  screen again without the busy state, so the progress bar does not flash every 5 s
- [x] 3 integration tests, 4 React and 4 Angular tests; `api/openapi.yaml` exported and both clients regenerated

**S3-24 — Campaign types** · asked for because the campaign list grew past what can be told apart by name: one
theme in every region of Germany is already two dozen rows
- [x] A campaign has any number of types (at most 10, 40 characters each). `campaign_type` and
  `campaign_type_assignment` (many-to-many); the name is the identity and is compared without case, so "Solar" and
  "solar" are one type and the first spelling stays
- [x] `CreateCampaign` and `PatchCampaign` take `types` as names: a name that is not a type yet becomes one, so the
  form needs no second call. In a PATCH a missing `types` leaves them alone and `[]` removes them all. A type that no
  campaign has any more is deleted, so a typo does not stay in the picker
- [x] `CampaignView.types` (alphabetical), read for a whole page in one query; `GET /campaigns/types` lists every
  type; `GET /campaigns?type=A&type=B` returns the campaigns that have **every** given type, counted and paged like
  the unfiltered list
- [x] React wizard (first step) and edit dialog: existing types are ticked in a menu, a missing one is typed next to
  it. A typed name that exists in another spelling ticks the existing type instead of adding a second one
- [x] React campaigns page: the types as badges under the name, and a "Filter by type" menu next to "Show archived"
  that only appears once a type exists
- [x] `scripts/seed-campaign-scenarios.mjs` sends `types`, reads a matrix file (`--file`, `--themes`, `--regions`)
  and logs in with the XSRF token — it had only ever been run with `--dry-run`, and the backend answered its login
  with 401. `scripts/campaign-scenarios-erneuerbare-de.json`: renewables in all of Germany as 23 radius regions × 4
  themes (docs/campaign-scenarios.md)
- [x] 5 unit and 8 integration tests, 13 React tests; the 9 Playwright flows pass against React; `api/openapi.yaml`
  exported and the React client regenerated
- [ ] Angular: not built, on request — the React frontend only while the trial runs (ADR-0015 asks for both; the
  Angular client was not regenerated either, so `frontend/` neither shows nor sends types and still works unchanged)

**Release v1.0:** success criteria of doc 01 are met.

## Icebox (after v1.0, ideas only)
Multi-user with Keycloak · Playwright-rendered crawling at scale · self-hosted Nominatim · change detection on websites → NEW_LOCATION signals · Outlook add-in to log contacts (reuses the owner's Outlook integration experience).
