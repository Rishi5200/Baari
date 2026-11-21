# 0016. The first platform admin on a real server

Date: 2026-11-21 · Status: Accepted

## Context
No service can create a `PLATFORM_ADMIN` (PLAN §9.2: clinics cannot grant it), and the only code that
created one was the dev seed, which must never run on a real server (its logins are public). A fresh
production database therefore had no login at all, and the deploy in Phase 9 could not be finished.

## Decision
`PlatformAdminBootstrap` (clinic module, internal) runs at startup when `BAARI_ADMIN_USERNAME` is set.
If no account with that username exists, it creates a `PLATFORM_ADMIN` with `BAARI_ADMIN_PASSWORD`
(username lowercased; password 8 to 72 characters, otherwise startup fails rather than creating an
account nobody can log in to). If the username exists it does nothing, so a later start, or a changed
password in the environment, never overwrites the account. If both instances race, the unique
username constraint keeps one row and the loser logs that the account was created elsewhere (in the
compose file `app2` starts after `app1` is healthy anyway). The password is never logged.

Rejected: a hand-written SQL insert with a BCrypt hash (error-prone, needs the operator to hash a
password); a "first visitor becomes admin" setup page (whoever finds the URL first owns the server).

## Consequences
- The deploy steps are: fill in `ops/.env` (including the admin login), start the stack, log in,
  create the clinic and its first admin under Clinics.
- Checked on the production stack with only the `prod` profile: the admin is created once, the
  password is not in the logs, the dev logins are rejected, and a clinic can be created.
- Changing the password later: every staff user, the platform admin included, has a **Change
  password** page (2026-11-22, `OwnPasswordService`). It asks for the current password; a wrong one
  counts as a failed login (five lock the account for 15 minutes and end all of the user's
  sessions). After a change the user's other sessions end and the current one stays. Finding
  sessions by user name needs Spring Session's indexed Redis repository
  (`spring.session.data.redis.repository-type: indexed`). Sessions opened before the switch use the
  same keys and keep loading, but they are not in the user-name index, so a password change can't
  end them, and one such session failed its next form post in the browser check. After upgrading,
  everyone should simply log in again. Changing `BAARI_ADMIN_PASSWORD` in the environment still does nothing to an
  existing account, on purpose.
