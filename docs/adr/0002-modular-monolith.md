# 0002. One deployable application, split into checked modules

Date: 2026-12-24 (in force since Phase 0, 2026-11-10; written down later) · Status: Accepted

## Context
Baari has clearly separate parts: the queue, the wait estimate, live updates, notifications, staff
accounts. They change for different reasons, but one person builds and runs them, on one server.

## Decision
One Spring Boot application. Each package under `com.baari` is a Spring Modulith module with a list
of modules it may use. A module's public types are its API; the rest sits in `internal`.
`ModularityTest` fails the build when a module reaches into another one or the dependencies form a
circle. `queue` depends on neither `eta`, `realtime` nor `notification`: it publishes events, and
they listen.

## Consequences
- Good: a queue change, its history and its outbox row are one database transaction. Between
  services that would need a saga or a two-phase commit.
- Good: one thing to build, deploy, watch and debug. Two instances of it already run side by side.
- Good: where to split later is visible. `notification` already reacts to Kafka
  events, not to method calls.
- Bad: every module scales and is deployed together. A clinic queue is nowhere near needing more.
- Bad: the modules share one database, and Modulith does not check SQL. Reading another module's
  tables is avoided by habit and review.

## Alternatives considered
- Microservices: network calls, several deployments and eventual consistency in the middle of
  "call the next patient", for no gain at this size.
- One application without checked modules: simpler on the first day, but the boundaries fade.
