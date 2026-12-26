# 0031. When Redis is away, patients notice nothing and staff are told quickly

Status: accepted, 2026-12-26

## Context
Redis holds staff sessions, rate limits, login locks and the messages between app instances. The queue
itself is in PostgreSQL. ADR 0014 says a request is let through when the rate limiter can't reach Redis,
but nobody had tried it. With Redis stopped in the production stack, every page tried and joining hung for
more than 12 seconds. The Redis client queues commands until the connection is back, for up to 60 s, and Bucket4j,
which talks to Redis itself, waits without any limit.

## Decision
1. **Every wait for Redis ends after 1 s** (`spring.data.redis.timeout`, `connect-timeout`, and
   `requestTimeout` in `RateLimitFilter`). An answer normally takes about a millisecond.
2. **While the connection is down, commands fail at once** (`REJECT_COMMANDS`), and the client tries to
   reconnect every second. The default pauses grow to 30 s, which would keep staff out after Redis is back.
3. **Patient pages and the TV ignore the staff session cookie** (`NoLoginPagesFilter`). They never use a
   login, but Spring looks it up on every page that comes with a cookie. The list of these addresses is the
   one `SecurityConfig` opens to everybody.
4. **Staff get a 503 with "try again in a moment"** (`RedisOutageFilter`), in English and Hindi, or as
   problem details from the API. Without Redis nobody can tell who is asking. The normal error page needs
   the login too, so it would fail as well.

Rejected:
- A copy of the sessions in PostgreSQL or in memory: a second truth, and a login disabled in one place would
  stay valid in the other.
- A second Redis with automatic failover: right for many clinics, too much for one small server.

## Consequences
- Measured on the production stack with Redis stopped: patient pages in 0.07 to 1.9 s, the staff message at
  once, login back 2 s after Redis returned.
- Good: patients can join, follow their token and cancel while Redis is away. Live updates still reach the
  phones connected to the instance where the change was made; the others get the new state within a
  minute (ADR 0020, quiet queues are refreshed).
- Bad: rate limits don't count during an outage. The limits per phone and per queue still do, because they
  are in PostgreSQL.
- Bad: a break of a moment that commands used to wait out now shows staff the 503 once.
- Bad: if Redis hangs instead of being gone, each request waits up to 1 s per lookup.
- `RedisOutageIT` pauses the real Redis, the hanging case, and makes real HTTP requests.
