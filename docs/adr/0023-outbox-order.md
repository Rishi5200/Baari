# 0023. One relay at a time, in the order events were written

Date: 2026-12-24 · Status: Accepted · Changes ADR 0011, decision 2

## Context
The outbox relay claimed rows with `FOR UPDATE SKIP LOCKED`, sorted by `created_at`. A review with two
instances and a stopped Kafka found three faults:

1. **Order.** While instance 1 waited for Kafka with the first event of a queue day, instance 2 skipped
   that locked row and sent the second one. "Completed" could reach consumers before "started".
2. **Sort key.** `created_at` is read before the queue day is locked, so two changes to one day can
   carry times that disagree with the order in which they happened.
3. **Outage.** The relay repeated as long as a batch was full, and it counted rows *claimed*, not rows
   *sent*. With Kafka down and 100 or more rows waiting it never stopped. It ran on the scheduler's only
   thread, so no other scheduled job ran either: 0 runs of a one-per-200 ms job in 32 seconds.

## Decision
- **One relay at a time.** The relay's transaction starts with `pg_try_advisory_xact_lock`. An
  instance that does not get the lock does nothing and tries again half a second later.
- **`insert_order`**, an identity column (V11), is the sort key. It is handed out at insert, while the
  queue day is locked, so within a day it always follows the event sequence.
- **`relayBatch` returns the rows it sent**, and the relay runs on a virtual thread of its own.

## Consequences
- Good: the events of a queue day reach Kafka in order, with any number of instances.
- Good: a Kafka outage delays events and nothing else.
- Good: Postgres drops the lock when the transaction ends, also when an instance dies.
- Bad: a second instance adds safety, not speed. A clinic makes a few
  events a minute, and one run sends up to 100 at a time.
- Unchanged: delivery is at least once. A crash between the send and the commit sends a row again, so
  consumers still remove duplicates by event id.
- `processed_event`, which remembers those ids, is now cleaned up after 30 days. Kafka keeps messages
  for 7.

## Tests
`OutboxRelayIT`: a second relay sends nothing while the first one is still sending; rows go out in the
order they were written although their times disagree; one failed send ends the run with 120 rows
waiting; other scheduled jobs keep running while Kafka is stopped.

## Alternatives considered
- `SKIP LOCKED` on whole queue days: keeps several relays busy, but needs a claim per day and more
  explaining, for speed nobody needs.
- Sorting by the per-day event sequence only: right within a day, but says nothing about which day is
  next, so one busy day could starve the others.
- Letting consumers sort: every consumer would need the same buffer and the same rules for gaps.
