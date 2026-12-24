# 0022. Telegram alerts by long polling

Date: 2026-12-24 · Status: Accepted

## Context
PLAN §11.4 describes Telegram alerts with a webhook: Telegram calls the app when a patient writes to
the bot. That needs a public HTTPS address, and the app is not deployed yet. The user chose to have the
app ask Telegram instead.

## Decision
- **Linking.** The token page links to `https://t.me/<bot>?start=<publicCode>`. When the patient presses
  Start, the bot receives `/start <publicCode>`, and `TelegramLinks` stores the chat id, encrypted, in
  `patient_channel`. The public code already is the patient's secret. The bot answers nothing else.
- **Receiving: `getUpdates` with a 25-second wait** (`TelegramBot`). Telegram allows one poller per bot,
  so the instances share a lease in Redis. A message is confirmed only after its link is stored.
- **An own thread for polling and one for sending.** With virtual threads enabled, Spring runs all
  fixed-delay jobs on one thread. A slow messaging service there would have held up the outbox relay.
- **An unreachable service ends the batch.** One alert uses up an attempt; the rest stay as they are for
  the next run. Otherwise the batch's rows would stay locked for one timeout each.
- **Linking plans the "come back" alert at once** if it is due. Alerts are planned from queue events, so
  a patient who links in a quiet queue would otherwise hear nothing until they are called.
- **The token is a secret.** It is part of every Bot API URL, so the HTTP client's exceptions are
  replaced by ones without the URL before they are logged or stored. Without a token Telegram is off
  and the button is not shown.
- The JDK's `HttpClient` is used; no new dependency.

## Consequences
- Works on a laptop and on a server, with no webhook secret to manage. A webhook set on the same bot
  blocks polling; Telegram's refusal is logged.
- Messages wait at Telegram for up to 24 hours while the app is off.
- An alert can be sent twice if the app stops between the send and the commit.
- The chat id is deleted with the other personal data after 30 days. A patient who wants no more alerts
  blocks the bot; the sends then fail and are given up after 5 tries.
