# ADR-0001: Modular monolith with Spring Modulith
- Status: Accepted · Date: 2026-09-22
## Context
There is one developer and one machine, and the pipeline stages are tightly related. Microservices would add network, deployment and consistency overhead without any benefit at this scale.
## Decision
Build a single Spring Boot application split into Spring Modulith modules (`campaign`, `collection`, `extraction`, `organization`, `scoring`, `lead`, `compliance`, `shared`). Modules communicate through persisted application events.
## Alternatives considered
Microservices + Kafka (too heavy, needs extra containers and RAM). A plain layered monolith (no enforced boundaries, and it would drift into a big ball of mud).
## Consequences
Boundaries are verified by tests. Modules can later be extracted into services because events are already the integration contract. The CV can honestly say "modular monolith, event-driven, outbox".
