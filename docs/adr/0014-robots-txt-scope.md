# ADR-0014: robots.txt governs crawling, not documented APIs
- Status: Accepted · Date: 2026-09-25 · Accepted by the owner 2026-09-26

## Context
The first real campaign run failed:

```
OSM | FAILED | robots.txt disallows https://overpass-api.de/api/interpreter
```

`https://overpass-api.de/robots.txt` says:

```
User-agent: *
Disallow: /api/
```

This is not a quirk of one host. The same check blocks the other documented APIs:

| Host | robots.txt | What it blocks |
|---|---|---|
| `overpass-api.de` | `Disallow: /api/` | the Overpass connector (S1-04), our primary source |
| `nominatim.openstreetmap.org` | `Disallow: /search`, `/reverse`, `/lookup` | geocoding (S2-09), exactly the endpoints it needs |
| `rest.arbeitsagentur.de` | none | nothing |

So with the current implementation, two of the three APIs doc 08 is built on can never be called. The product cannot
collect anything.

`PoliteHttpClient` applies robots.txt to every outbound request. The documents never asked for that:

- doc 08: "per-host token bucket, retry with exponential backoff on 429/5xx, honours `Retry-After`, **robots.txt for
  websites**."
- doc 08 source matrix: the "Limits we enforce" cell for Overpass reads "1 query at a time, `[timeout:180]`,
  ≤ 50 queries/day". robots.txt appears only in the row for company websites.
- ADR-0007: "company websites (**robots.txt-compliant**)".

The implementation is stricter than the specification, and the extra strictness is what breaks it.

This went unnoticed because the S1-04 tests stub robots.txt with `Allow: /`. The fixture asserted the answer we
wanted instead of the one the real host gives, so the connector passed its tests and had never worked in reality.

## Decision
robots.txt is enforced for **crawling**: fetching pages a site publishes for human readers, which is source 2
(company websites) and anything like it added later. It is **not** consulted when calling an API that its operator
publishes for programmatic use and governs with its own usage policy.

The distinction is a list of hosts in configuration, `leadlens.http.api-hosts`, not a flag on a call site, so that
"which hosts do we treat as APIs, and why" is one auditable place that a reviewer can read.

Everything else these hosts ask for is still enforced, and is the real contract with them:

| Host | What we honour |
|---|---|
| `overpass-api.de` | one query at a time, ≥ 10 s apart, `[timeout:180]`, ≤ 50 queries/day, identifying UA with a contact address |
| `nominatim.openstreetmap.org` | 1 request/second, results cached forever, identifying UA with a contact address (OSMF usage policy) |
| `rest.arbeitsagentur.de` | 1 request/second, documented API key |

Company websites keep full robots.txt enforcement, including `Crawl-delay`, and the crawler is where the legal
argument of doc 12 actually lives.

## Alternatives considered
**Point the connector at a mirror.** `overpass.kumi.systems` and `overpass.private.coffee` serve no robots.txt, so
the current code would work against them unchanged. Rejected as the primary answer: it fixes one host by accident
rather than the rule that is wrong, leaves Nominatim broken, and moves our load onto a volunteer mirror to avoid a
file rather than because it is the right endpoint.

**Honour robots.txt everywhere and give up on Overpass and Nominatim.** That is the current behaviour. It ends the
project: doc 01's whole premise is OSM plus company websites.

**Ignore robots.txt everywhere.** Rejected. It is the one thing that makes the website crawler defensible, and
CLAUDE.md forbids it for good reason.

## Consequences
- `PoliteHttpClient` takes the API host list and skips the robots check for those hosts only. The rate limit, the
  retry policy and the User-Agent are unchanged for every host.
- A host is added to that list only when its operator publishes it as an API and states its own limits. The entry
  is worth a line in doc 08 saying which policy we are honouring instead.
- CLAUDE.md's "Do NOT bypass robots.txt" keeps its meaning for crawling, which is what it is about, and gains a
  sentence saying so.
- The S1-04 WireMock fixture is changed to serve the robots.txt the real host serves, so the connector is tested
  against the world as it is. A test that stubs a dependency into agreeing with us is worse than no test.
