# 0030. Strangers can't lock staff out, a phone number says less, images are patched

Date: 2026-12-25 · Status: Accepted (amends 0029)

## Context
The security review (ADR 0029) accepted two risks and left the software inside the container images
unchecked:

1. Anyone who knew a staff username could lock it for 15 minutes with five wrong passwords.
2. Joining with somebody else's phone number answered "You already hold token A-012". With the number on the
   TV, that tells who in the waiting room the phone number belongs to.
3. Nobody had looked up the images' system packages.

## Decision
**1. Browsers the user logged in with before are counted apart** (`KnownBrowsers`, the "device cookie" OWASP
describes). A login leaves a random cookie; Redis keeps its hash per username for 90 days after the last
login, at most 20 per username. Five wrong passwords still lock for 15 minutes, but:

- all unknown browsers share one count, as before, so many addresses don't buy more guesses;
- each known browser has its own count, so strangers can't lock it.

The cookie never logs anyone in. Someone who steals it still needs the password and has five tries. A password
change, a reset by the admin and a disabled login forget every browser except the one in use.

Rejected: counting per address (an attacker with many addresses gets more guesses, and a clinic's phones
share one address); a CAPTCHA (a third party would see every login).

**2. The online answer no longer names the token**: "This phone number already has a token in this queue. Open
the page you got when you joined, or ask at reception." Reception, who can see the list anyway, is still
told the number.

**3. The packages of every image were looked up in the public OSV database.**

| Image | Found | Changed |
|---|---|---|
| App and demo driver | 84 entries that Ubuntu had already fixed | The Dockerfile installs the pending updates: 0 left |
| Caddy 2.11.9 | Built with a Go version whose web server can be crashed by a request over the size limit (CVE-2026-97054), a limit ADR 0029 had just added | Built again from the same Caddy version with the current Go (`ops/caddy/Dockerfile`), system packages updated |
| Kafka 4.3.1 | 30 entries in its Java libraries | 4.3.2: 0 left |
| PostgreSQL 17, Redis 7 | Nothing with a fix available | Pulled again |

## Known and accepted
- **A login from a new computer can still be blocked** while strangers keep guessing. Reception's own
  computer works, and the wait is 15 minutes.
- **The answer still says that a phone number has a token today**, and someone can take a place with another
  person's number. Hiding that would mean giving two tokens to a patient who joins twice; proving whose
  number it is needs a code by SMS. Trying many numbers is slow and visible: 30 joins
  a minute per address, and every number that has no token yet puts a new one in the queue.
- **What is left in the images** either has no fix yet, or sits in parts Baari doesn't use: Kafka's image has
  Alpine tools that no request reaches (Kafka is only on the internal network), and Caddy contains libraries
  for tracing and for unpacking zstd, which are switched off or never called.
- An image only gets newer packages when it is built again: `--pull --no-cache` for a release.

## Tests
`StaffLoginIT` (known browsers: not locked by strangers, own limit, only for the people who used it, shared
computer, forgotten after 90 days and after a reset), `TokenServiceIT` and `QueueApiSecurityIT` (what the
answers say). The lock and the answers were also tried on the running stack.
