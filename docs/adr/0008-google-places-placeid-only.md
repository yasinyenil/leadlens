# ADR-0008: Google Places used for discovery only; store place_id
- Status: Accepted · Date: 2026-09-22
## Decision
The Places connector (Phase 3, optional) calls Text Search (New) with a minimal field mask, stores only `place_id` (allowed indefinitely by Google's terms) and uses the website URL transiently to enqueue our own crawl. Other Places fields are not persisted. A quota cap is set in Cloud Console to prevent cost surprises.
## Consequences
Places improves discovery without making the DB a derived copy of Google data.
