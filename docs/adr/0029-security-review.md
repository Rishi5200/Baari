# 0029. What the security review changed

Date: 2026-12-25 · Status: Accepted (two of the accepted risks and the images are followed up in 0030)

## Context
The whole app was reviewed as an attacker would look at it: logins, roles, other clinics' data, patient
links, forms, stored data, containers, libraries and the Git history. Then the running stack was attacked on
the developer's own computer: pages of other roles, another doctor's queue, forms without their token,
forged proxy headers, wrong TV keys, hidden paths, oversized and broken input.

Nothing let anyone see or change data that isn't theirs, and the Git history holds only the demo's public
values. What came up were ways to overload the app and a few rough edges.

## Decision
| Found | Changed |
|---|---|
| `HEAD` requests ran the token page without being counted by the rate limit | `HEAD` counts as `GET` |
| The clinic, join and login pages had no limit | 600 a minute per address, like the token page |
| One token link could open any number of live streams, each costing database reads on every change | 10 per link and instance; the page then asks with plain requests (ADR 0028) |
| Request bodies of any size were read | Caddy refuses more than 64 KB |
| Opening the login page stored a session for 12 hours | 1 hour; a login extends its session to 12. A form left open longer is shown again instead of a 403 |
| A NUL character in a name gave a 500; marks that reverse the writing direction could garble a line on the console | Invisible characters are removed from names, except the joiners Hindi needs |
| Passwords were limited to 72 characters, but BCrypt takes 72 bytes, and a Hindi letter is three | The limit counts bytes (`@NewPassword`) |
| Known holes in libraries that Kafka and Tribuo bring along | Newer snappy, lz4 and beanutils; JLine, a command line shell we never open, is left out |
| The development database, Redis and Kafka could be reached from the same Wi-Fi with well-known passwords or none | Their ports are open to this computer only |
| The build on GitHub had a token with the repository's default rights | Read only |
| App containers kept root powers they never use | None, and no way to get them |

## Known and accepted
- **Anyone who knows a staff username can lock it for 15 minutes** with five wrong passwords (PLAN §9.1).
  People who are already logged in are not affected. Counting per address instead would let an attacker with
  many addresses guess more.
- **Anyone who knows a phone number can find out that it holds a token today**: joining with it answers "You
  already hold token A-012" (PLAN §6.1), or can take a place in its name. Only a code sent by SMS would
  prove whose number it is.
- **The TV's key is part of its address**, because a TV has no keyboard. It shows numbers, never names, and
  reception can replace it.
- Redis, Kafka and PostgreSQL talk without encryption inside the compose network, which nothing else joins.

## Tests
`RateLimitIT`, `SseHubTest`, `StreamIT.theEleventhStreamOfOneTokenIsRefusedButThePageCanStillAsk`,
`StaffLoginIT`, `PlainTextTest`, `NewPasswordTest`, `TokenServiceIT.hiddenCharactersInANameAreRemoved`. The
body limit and the container settings were tried on the running stack; the libraries were looked up in the
public OSV database.

## Not checked
The operating system packages inside the container images, and an independent penetration test.
