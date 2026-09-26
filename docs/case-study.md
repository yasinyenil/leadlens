# Case study: building LeadLens

*A B2B lead research tool that stays inside the law, runs on one PC with a 4 GB graphics card, and was built story
by story as a way to learn Java and Spring coming from .NET.*

## The problem
Finding prospects for a B2B offer — "warehouses in North Rhine-Westphalia", "cold stores around Cologne" — is manual
work spread over maps, job boards, company websites and registers. Tools that automate it usually do so by scraping
LinkedIn or Google Maps, which their terms forbid, and by sending everything to a cloud AI. LeadLens set out to do
the same research with three constraints, all written down before the first line of code ([docs/01](01-vision-and-scope.md)):

1. **Only sources that allow it** ([ADR-0007](adr/0007-legal-sources-only.md)): OpenStreetMap, the Bundesagentur für
   Arbeit's job search API, company websites within robots.txt, Wikidata, lists the operator is entitled to use, and
   Google Places only as far as its terms go ([ADR-0008](adr/0008-google-places-placeid-only.md)).
2. **No cloud AI** ([ADR-0004](adr/0004-local-llm-ollama.md)): a local model through Ollama, on a GTX 1650 with 4 GB.
3. **GDPR and UWG by design** ([docs/12](12-compliance.md)): business role data only, provenance for every field, a
   suppression list, retention, subject requests, and no bulk email at all.

## Architecture in one paragraph
A modular monolith ([ADR-0001](adr/0001-modular-monolith.md)) in Spring Boot 4.1 with Spring Modulith: `campaign`,
`collection`, `extraction`, `organization`, `scoring`, `lead` and `compliance` are packages whose boundaries a test
enforces, and which talk through transactional events (an outbox, in .NET terms) rather than calls where the caller
does not need an answer. PostgreSQL 17 carries everything: PostGIS for the map and radius search, pgvector for
"companies like this", `pg_trgm` for fuzzy names ([ADR-0002](adr/0002-postgres-postgis-pgvector.md)). JobRunr runs
the crawls, schedules and nightly jobs ([ADR-0003](adr/0003-jobrunr.md)). The Angular 22 SPA uses signals, standalone
components and a client generated from the committed OpenAPI contract ([ADR-0011](adr/0011-openapi-contract.md)).

```mermaid
flowchart LR
  RUN[Campaign run] --> CONN[Connectors<br/>OSM · Jobsuche · websites · Wikidata · CSV · Places]
  CONN --> RAW[(raw_document<br/>hash-deduplicated)]
  RAW --> RULES[Rules<br/>address · phone · register · VAT]
  RULES --> LLM[Local LLM<br/>only what rules cannot read]
  LLM --> ER[Entity resolution<br/>register · domain · phone · name + distance]
  ER --> ORG[(organization<br/>+ provenance per field)]
  ORG --> SCORE[Fit + intent score]
  SCORE --> LEAD[Lead · status · notes · export]
```

## Decisions that shaped it
- **Rules first, the LLM second** ([ADR-0010](adr/0010-rules-first-llm-second.md)). A 2-billion-parameter model on a
  4 GB card is slow and occasionally wrong. Addresses, phone numbers, register entries and VAT ids have formats, so
  regular rules read them; the model only gets what rules cannot, answers into a strict JSON schema, and a field that fails
  validation against the page is dropped rather than stored. Structured sources (OSM, Wikidata, Jobsuche, CSV) never
  touch the model at all. For tests and CI there is a fake model, so nothing depends on a GPU.
- **Entity resolution with a human in the loop.** The same warehouse appears in OSM (the name on the gate), in a job
  posting (the employer) and on the company's Impressum (the registered name). Exact keys merge automatically;
  "similar name nearby" goes to a review queue instead, because a wrong merge is worse than a duplicate. A source
  priority decides which name wins, and the loser becomes an alias.
- **robots.txt governs crawling, not APIs** ([ADR-0014](adr/0014-robots-txt-scope.md)). The first real run failed:
  the HTTP client applied robots.txt to everything, and Overpass and Nominatim disallow exactly the endpoints their
  documented APIs live on. The documents already drew the line the code did not; the fix was an explicit list of API
  hosts governed by their operators' usage policies instead — and a rule that no crawled website may ever join it.
- **Compliance as features, not paperwork.** The suppression list stores only SHA-256 keys of normalised values plus a
  masked hint, so the list of people who objected is not itself a contact list. Subject requests find
  and erase a person across modules through one interface each module implements, and suppress them so the pipeline
  never collects them again. The retention job, the audit log and the legal templates
  ([docs/legal](legal/)) state only what the code actually does.
- **One image, two languages.** German translations load at runtime before the app starts, so the container stays one
  nginx image and the end-to-end tests keep testing the English source while a German browser gets German.

## How it was built
Forty-one stories in three phases ([docs/13](13-roadmap-backlog.md)), one pull request each, every one with
acceptance criteria ticked in the backlog, unit tests, integration tests against a real PostgreSQL (Testcontainers),
and a note on the Java concept it introduced with its .NET counterpart (`@Transactional` ≈ `TransactionScope`,
`@ApplicationModuleListener` ≈ a queue consumer, `List<T>` injection ≈ `IEnumerable<T>`). Fourteen architecture decision
records keep the why next to the code; a decision that would contradict one gets a new ADR first.

At v1.0 the backend has about 17,000 lines of Java with 53 unit test classes and 34 integration test classes
(191 integration tests), the frontend about 3,400 lines of TypeScript with 124 unit tests, and 9 Playwright flows run
against the real container images on every pull request.

## What went wrong, and what it taught
- **CI had never run.** A job-level `if:` used `hashFiles()`, which GitHub rejects there, so the whole workflow
  failed to start — silently, from the first commit on, while pull requests claimed "CI runs the integration tests". The fix was a
  small `detect` job; the lesson was to look at a green check, not assume it.
- **Tests that passed alone failed together.** Asynchronous listeners from one integration test wrote into the next
  one's database. The cure was an extension that waits for the event registry to drain, then truncates the tables.
  Later, a frontend test raced a closing dialog: the text it waited for was also in the dialog. Both were real
  ordering bugs in the tests, not flakes.
- **A domain on the suppression list did not suppress.** Companies whose website has no public suffix produced no
  registrable domain, so the check had nothing to compare. The pipeline and the export now also compare the
  website's host. The end-to-end tests found a sibling: entity resolution correctly merged a second test run's
  companies into the first run's, because they shared an address.
- **The icons were never icons.** The page loaded the Material Symbols font from Google while Angular Material looked
  for the older Material Icons class, so every icon rendered as its ligature name — and loading fonts from Google's
  CDN is itself a GDPR problem in Germany. Fonts are now self-hosted and the icon class is set explicitly.
- **A password in an example file.** A commit had put the admin password into `.env.example`. It was removed, and the
  lesson recorded: secrets live only in the git-ignored `.env`, as a hash.

## What is next
Ideas after v1.0 are in the icebox of [docs/13](13-roadmap-backlog.md): multi-user login with Keycloak,
JavaScript-rendered crawling, a self-hosted Nominatim, and change detection on company websites as a new buying
signal. The first real outreach waits for a lawyer's or the IHK's look at the legal templates.
