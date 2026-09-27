# 09 — Processing Pipeline

Guiding principle: **rules first, LLM second, human last.** With 4 GB VRAM the LLM is the bottleneck,
so it only does work that deterministic code cannot do.

```mermaid
flowchart LR
  A[raw_document] --> B[Clean text<br/>jsoup + boilerplate removal]
  B --> C[Rule extractors<br/>phone, email, HRB, VAT, PLZ+city, legal form]
  C --> D{Enough for a<br/>candidate?}
  D -- "OSM/Jobsuche JSON:<br/>yes (structured)" --> F
  D -- "Website text:<br/>needs LLM" --> E[LLM structured extraction<br/>qwen3.5:2b-q4_K_M, temp 0, JSON schema]
  E --> V[Validate + self-correct<br/>max 2 retries]
  V --> F[OrganizationCandidate]
  F --> G[Entity resolution]
  G --> H[Categorize<br/>taxonomy + WZ]
  H --> I[Embed<br/>nomic-embed-text]
  I --> J[Score per campaign]
```

## 1. Rule extractors (`extraction.rules`)
| Extractor | Method |
|---|---|
| Phone | libphonenumber `findNumbers(text, "DE")` → E.164 |
| Email | RFC-lite regex + de-obfuscation (`[at]`, `(at)`, ` at `) |
| Register | `(HRB|HRA|GnR|PR|VR)\s*\d+\s*[A-Z]?` + court `Amtsgericht\s+[\wäöüß\- ]+` |
| VAT ID | `DE\s?\d{9}` |
| Address | PLZ + city regex `\b\d{5}\s+[A-ZÄÖÜ][\wäöüß\-. ]+` near a street line |
| Legal form | Dictionary: GmbH, GmbH & Co. KG, AG, SE, KG, OHG, UG (haftungsbeschränkt), e.K., GbR, eG, e.V. |
| Managing directors | Pattern `Geschäftsführer(in)?:?\s*(.+)` / `Vertreten durch` (split on `,` `und` `&`). The LLM confirms these |

## 2. LLM extraction (`extraction.llm`)
- `LlmGateway.extract(ExtractionRequest)` → Spring AI `ChatClient...entity(ExtractedOrganization.class)` with Ollama options
  `temperature=0`, `num_ctx=8192`, `think=false`, format = the JSON schema of the record. Spring AI 2.0 self-correcting structured output retries validation failures (max 2).
- Input: `clean_text` truncated to 6,000 characters (Impressum section first) **plus** the rule results as hints.
- Prompts live in `src/main/resources/prompts/*.st` (StringTemplate), versioned as `extract-org@v1`, and the version is logged in `llm_call.prompt_version`.

```java
public record ExtractedOrganization(
    String legalName, String legalForm,
    Address address, String registerCourt, String registerNumber, String vatId,
    List<ExtractedPerson> managingDirectors,      // name + role only
    List<String> phones, List<String> emails,
    String shortDescription,                      // <= 300 chars, German or English as on the page
    String employeeRangeGuess,                    // one of the enum values or null
    boolean isStaffingAgency
) {}
```
The record deliberately has **no** evidence field. A quote the model returns would have to be checked against the
text anyway, so S1-08 takes it from the text directly: `ImpressumExtractor` finds the line each accepted value
stands on and writes it to `field_provenance.evidence`. A quote therefore cannot be invented.

**Validation (in Java, not trusted to the LLM):** register number format, VAT ID checksum, PLZ exists in `plz-de.csv`, every email/phone must literally occur in the source text (hallucination guard). If a field fails, it is dropped and a `validation_errors` entry is logged. Phone numbers and emails are taken from
the rules alone: libphonenumber and the email rule have already read the whole page, so the model can add nothing
there except mistakes.

## 3. Keyword expansion (`campaign`)
The seed "warehouse" goes to the LLM (prompt `expand-keywords@v1`), which returns ≤ 15 German/English synonyms (Lager, Lagerhalle, Logistikzentrum, Kontraktlogistik, Fulfillment, 3PL, …),
≤ 8 OSM tags chosen **only from** `osm-tag-catalog.json`, and ≤ 5 negative terms (e.g. "Lagerfeuer"). The wizard shows them as chips;
when the campaign is saved, the ones the user ticked are stored with `approved=true` and the rest with `approved=false`.
Only approved terms are used. A tag outside the catalog is dropped and recorded in `llm_call.validation_errors`.
Approved NEGATIVE terms are applied by every connector that searches by term: Overpass adds `["name"!~"…",i]` to each
statement of the query, and Jobsuche, whose API has no "not" parameter, drops postings whose title, occupation or
employer contains one. A seed such as "Solar" otherwise also finds every tanning studio called "Solarium".

## 4. Taxonomy & categorization
- On campaign creation the LLM proposes 5–10 categories with descriptions (prompt `propose-taxonomy@v1`). The user edits and saves them.
- Classification prompt `classify@v1`: input = org name, description, OSM tags, job titles, plus the category list. Output = `[{code, confidence}]` (max 2), chosen from the list only, plus a WZ 2008 division (2-digit, chosen from `wz2008-divisions.json`).
- Confidence < 0.5 → category `UNCLASSIFIED`. These organizations appear in a review queue in the UI.
- Implemented (S2-03): classification runs after every `OrganizationUpserted`, but only for a campaign that has a
  taxonomy, and only when the model's input changed (name, description, the 5 newest job titles, the categories;
  `organization_classification.input_hash`). A manual assignment (status MANUAL) is never overwritten. The WZ division
  fills `organization.wz_code` once and is proved as field `wz_code` (method LLM). A code outside the category list or
  an unknown division is dropped and recorded in `llm_call.validation_errors`.

## 5. Entity resolution (`organization.internal.matching`)
Normalisation: lowercase, `unaccent`, strip legal forms and punctuation, `&`→`und`, collapse whitespace.
Matching in order. The first rule that hits wins:

| # | Rule | Action |
|---|---|---|
| 1 | Same `register_court` + `register_number` | merge |
| 2 | Same registrable domain (via `InternetDomainName.topPrivateDomain`, excluding free-mail/hosting domains) | merge |
| 3 | Same E.164 phone (non-generic hotline list excluded) **and** name trigram similarity ≥ 0.5 | merge |
| 4 | Name similarity ≥ 0.85 **and** any location within 200 m | merge |
| 4b | The candidate is a **site operator** (the company behind a wind farm or solar park) **and** exactly one organization has the same normalised name | merge. One operator runs parks that share no domain, register entry or location; with two firms of that name it is a new record instead |
| 5 | Name similarity ≥ 0.7 **and** same city, or embedding cosine ≥ 0.92 | candidate pair → **review queue** (UI: merge / keep apart) |
| — | otherwise | new organization |

Implemented (S2-01, S2-05): all five. Rule 4 arrived with S2-01, because job postings carry neither a register entry
nor a domain. Rules 4 and 5 never pair two records whose domains are both known and differ. Resolution for one
normalized name and one domain is serialised with a transaction-scoped advisory lock, since documents are processed
concurrently.
- Rule 3 excludes service numbers, which front call centres and whole groups of companies: `+49 800` (toll-free),
  `+49 180` (shared cost), `+49 900` (premium), `+49 137`/`+49 138` (mass calls). `OrganizationResolver.isHotline`.
- Rule 5 runs after each sighting (name + city, against every city the organization has a location in) and after each
  new embedding (the nearest neighbour at cosine ≥ 0.92). A pair is stored once in `merge_candidate`, whatever its
  status, so a pair kept apart is never proposed again. The queue is not per campaign: organizations are shared.

A merge keeps the older ID, points `merged_into` of the other record to it, moves children (locations, contacts,
people, aliases, signals, provenance, categories, classifications) over, and adds the losing name as an alias
(source `MERGE`). Leads follow in `lead` (`OrganizationsMerged`): one lead per campaign stays, with both histories and
the earlier first sighting. Old links to the merged ID resolve to the survivor.
Field conflicts are resolved by source priority: MANUAL > WEBSITE(Impressum) > PLACES > WIKIDATA > OSM > JOBSUCHE > CSV. Within the same source the newer observation wins.
Today that applies to the name, on a sighting and on a merge alike; every other field is only filled while empty,
because overwriting a legal field is a correction for a person (manual corrections, S3-01).

The duplicate-rate test (`DuplicateRateIT`, fixture `fixtures/entity-resolution/sightings.json`): 16 sightings of 10
companies. No false merge; 12 organizations automatically (20 % duplicates: two companies with a second site that
only a person can confirm); the review queue holds exactly those two pairs plus one pair of look-alike but different
companies; after the review, 10 organizations.

## 6. Embeddings & semantic search
Text = `name + description + category labels + top 5 job titles`, embedded with `nomic-embed-text` (prefix `search_document: `). Queries are embedded with the prefix `search_query: `.
Uses: "similar companies" (kNN on HNSW index), semantic filter in search, and match rule 5.

Implemented (S2-04): a sighting, a classification or a new job posting sets `organization.embedding_stale`. The
`EmbeddingJob` (JobRunr, every 5 minutes, 200 at a time) rebuilds the text, and calls the model only when its SHA-256
differs from `embedding_hash`; if Ollama is down the rest stay stale for the next run. Search: the leads `q` returns the
full-text hits **plus** up to 100 organizations whose embedding is within cosine similarity 0.6 of the query
(`leadlens.search.*`); without the model it falls back to full text. `similarTo` keeps the 20 most similar.
`GET /organizations/{id}/similar` backs "similar companies" on the profile.

## 7. Scoring (`scoring`)
`score = fit (0–60) + intent (0–40)`. Weights can be edited per campaign in `campaign.scoring_weights`. Defaults:

| Component | Points | Rule |
|---|---|---|
| Category fit | 0–30 | top category confidence × 30 (0 if UNCLASSIFIED or disqualified category) |
| Region | 0–15 | inside region: 15. Within +25 km buffer: 7 |
| Size | 0–15 | by `employee_range` vs campaign target (default: 10–249 → 15, 250+ → 10, 1–9 → 5, unknown → 5) |
| Job postings | 0–25 | 1 relevant posting in 30 days: 15, 3 or more: 25 (staffing agencies excluded) |
| New location / expansion | 0–10 | NEW_LOCATION signal within 90 days |
| Reachability | 0–5 | has phone or contact form |

`score_breakdown` stores each component, and the UI explains every score.
Recalculation happens on `OrganizationUpserted`/`SignalDetected` and nightly for all active campaigns (signals age out).

Implemented (S2-06), in `scoring.internal.ScoreModel` (a pure function, unit-tested rule by rule):
- Each rule yields a share of its component; the share times the component's maximum gives the points. The maximum
  is `campaign.scoring_weights[code]` when present (codes `categoryFit`, `region`, `size`, `jobPostings`,
  `expansion`, `reachability`), else the default above. The total is capped at 100.
- Category fit uses the best of *this campaign's* categories; a MANUAL assignment counts with confidence 1. There is
  no "disqualified category" in the taxonomy yet, so that clause has nothing to act on.
- Region: the nearest known site of the organization against `campaign.region_polygon` in PostGIS (inside, within
  25 km, outside). No site with coordinates scores 0 ("No known location").
- Size: the campaign target is the default above; campaigns have no target field yet.
- Job postings: JOB_POSTING signals of the organization dated within 30 days; every posting the campaign collected
  counts as relevant, because the collection already searched for the campaign's keywords.
- Reachability: a PHONE or FORM_URL contact point.
- Also recalculated on `OrganizationClassified` (classification runs after the sighting, so the category would
  otherwise wait for the night) and after a merge, for the survivor's leads. The nightly `RescoringJob` runs at 02:40.
- Events can overtake each other: a score is stored only if it was computed later than the stored one
  (`lead.last_scored_at`; a lead created before its first score carries `-infinity`).
