# 0025. A day nobody closed is closed by the system

Date: 2026-12-24 · Status: Accepted

## Context
Reception closes the day when the clinic is done. If they forget, the day stayed open for good: staff
actions only ever work on today's day, so nobody could close it the next morning. Its patients
went on seeing their place in the line on the token page, days later.

## Decision
`ForgottenDayJob` closes every day that is not closed and over: from 3 a.m. on the following day, in the
clinic's time zone. It runs hourly, because clinics can be in different time zones, and when the app
starts, for a machine that is off at night. Closing does exactly what the button does (open tokens
expire, a running consultation is completed and flagged `AUTO_CLOSED`, which keeps it out of the
statistics). The history shows `SYSTEM` instead of a user.

**Patients get no message.** "The queue has closed" at 3 a.m. helps nobody. The event carries
`automatic`, and the notification planner leaves it at that. The token page shows the real state.

## Consequences
- Good: no old day stays open, whatever reception does.
- Good: safe on several instances: closing takes the day's lock and reads its status again.
- Bad: a clinic that sees patients past 3 a.m. would have its day closed. Such a clinic needs a
  setting for this hour; none exists yet.

## Tests
`QueueDayServiceIT.ForgottenDays`: open at 2:59, closed at 3:00 in the clinic's own time zone; the
events name the system; closed days and today's day are left alone. `NotificationIT`: no message.

## Alternatives considered
- Close yesterday's day when today's is opened: does nothing over a weekend or a holiday.
- Let staff close old days by hand: the people who forgot would have to remember.
