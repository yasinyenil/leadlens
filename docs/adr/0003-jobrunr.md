# ADR-0003: JobRunr for background and scheduled jobs
- Status: Accepted · Date: 2026-09-22
## Context
Crawling and LLM extraction are long-running, must survive restarts, need retries and per-campaign cron schedules, and should be observable.
## Decision
Use JobRunr (open-source) with `jobrunr-spring-boot-4-starter`, Postgres storage, and its dashboard on :8000. The LLM job concurrency is limited to 1 via a dedicated server queue / mutex.
## Alternatives considered
`@Scheduled` (no persistence or retries), Quartz (older API, no dashboard), Spring Batch (built for ETL chunks, heavy for this use case).
## Consequences
It is the Hangfire equivalent, which is a familiar mental model. If a JobRunr upgrade ever breaks Boot compatibility, the fallback is `@Scheduled` plus a `job` table, because job classes are plain services.
