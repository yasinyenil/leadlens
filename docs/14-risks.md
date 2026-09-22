# 14 — Risk Register

| # | Risk | Prob. | Impact | Mitigation | Trigger / owner action |
|---|---|---|---|---|---|
| R1 | 4 GB GPU too slow for volume | High | Medium | Rules-first (≈60 % of documents skip the LLM), nightly batches, one model at a time, `medium` profile once the GPU is upgraded | Backlog > 2 nights → reduce crawl scope or upgrade GPU (RTX 3060 12 GB ≈ €250 used) |
| R2 | LLM hallucinated contacts | Medium | High | Literal-occurrence check for emails/phones, validators, evidence quotes, eval set | Eval accuracy drops → block prompt change |
| R3 | Legal (GDPR/UWG) | Medium | High | Doc 12, no bulk send, suppression, retention, provenance | Before first real outreach: lawyer/IHK check |
| R4 | Source blocks or API change (Overpass load, Jobsuche API) | Medium | Medium | Politeness, caching, graceful failure per connector, multiple sources | `source_run` FAILED 3× → alert on the dashboard |
| R5 | Duplicate/merge errors | Medium | Medium | Conservative auto-merge, review queue, soft merge (reversible) | Duplicate rate > 3 % in top-100 |
| R6 | Scope creep, never finishing | High | High | Phased releases, icebox, one story per session | Phase overrun > 50 % → cut stories to the icebox |
| R7 | Learning curve Java/Spring slows reviews | Medium | Low | CLAUDE.md asks for .NET analogies; small PRs | — |
| R8 | Claude Code cloud sandbox lacks Docker/Ollama | High | Low | Unit tests with fakes, integration in CI, LLM eval run locally | — |
| R9 | Data loss on the PC | Low | High | Daily pg_dump, weekly off-site copy, BitLocker | — |
| R10 | Version drift (Boot 4.x / Angular / Spring AI) | Medium | Low | Pinned versions, Dependabot weekly, CI | — |
