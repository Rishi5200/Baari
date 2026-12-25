# 0026. Staff pages say what to do next, and start with today's queues

Date: 2026-12-25 · Status: Accepted

## Context
The first staff pages showed what the system knows: token states, every action as a button on every row,
a start page of bare links. Somebody at a front desk with ten people waiting has one question: what do
I press now? The first person who tried it was also puzzled by Telegram's own "Start" page, which
opens after "Get alerts on Telegram".

## Decision
1. **The start page is today's queues**: one card per queue with its status, who is being seen and how
   many wait. `/staff/queues` shows the same page. It refreshes itself every 20 seconds while visible.
2. **The console says the next step in one sentence** ("A-069 has been called. Press "Patient is in" when
   they go in."), and only the button for that step is filled. "Call next" stays usable, but quieter,
   while somebody is called or with the doctor. Rare actions (priority, cancel) are behind "⋯".
3. **Everyday words** instead of state names, in English and Hindi. The states in the API, the events and
   the database keep their names.
4. **One stylesheet, no framework, no web fonts.** The pages keep the strict content security policy
   (no inline styles, nothing from other sites) and stay light on a phone.
5. **Telegram: explain the one tap.** A Telegram bot may not write to anybody who has not pressed
   Start, so the step can't be skipped. The token page says so in two steps, and on a computer shows a
   QR code that opens the chat on the phone.

## Consequences
- Good: a new receptionist can follow the sentence; nothing has to be learned first.
- Good: no change to the queue rules, the API or the database.
- Bad: priority and cancel take one more click.
- Bad: the console script has no automated tests. It was clicked through in a browser.

## Tests
`LivePagesIT` (the start page per role and language), `WebModelAdviceTest` (which menu entry is marked),
`TelegramIT` (the QR code is on the token page only when a bot is set up).

## Alternatives considered
- A component library or Tailwind: a build step and a dependency for about a dozen pages.
- Alerts without Telegram's Start: Telegram does not allow it. SMS needs a paid provider.
