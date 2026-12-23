# 0018. Analytics computed on request, not kept in aggregate tables

Date: 2026-12-23 · Status: Accepted

## Context
The clinic admin needs patients served, median and p90 wait, no-show rate, estimate accuracy and the
busiest hours (PLAN §2.2 screen 7). PLAN §11 sketches an `AnalyticsAggregator` Kafka consumer that
keeps daily totals; ADR 0011 left it out.

## Decision
- A new module `analytics` (may call `clinic` and `common`) with one read-only service. It runs two
  SQL queries over `queue_day`, `token`, `token_event` and `eta_prediction` when the page is opened.
  It reads those tables directly and never writes to them.
- Ranges are capped at 92 days. A clinic has a few hundred tokens a day, and the queries start from
  the clinic's queue days, so only its own tokens in the range are read.
- Medians for the whole range come from every wait, through `GROUPING SETS`; they can't be derived
  from daily medians, which is what an aggregate table would hold.
- No-show rate = no-shows / (no-shows + patients seen). Closing the day turns `NO_SHOW` into
  `EXPIRED`, so a past no-show is an expired token with a `NO_SHOW` event. The accuracy page counted
  only the status and lost them once the day closed; it now uses the same rule.
- Wait = joining to the start of the consultation, the same quantity the estimates predict.

## Consequences
- No second copy of the numbers that could drift from the tokens, and nothing to rebuild when a
  definition changes.
- Every page view costs two queries. If a clinic group ever needs years of data, an aggregate per
  day can be added behind the same service.
