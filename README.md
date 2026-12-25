<div align="center">

# Baari

**A clinic queue that tells patients when their turn will come**

[![CI](https://github.com/Rishi5200/Baari/actions/workflows/ci.yml/badge.svg)](https://github.com/Rishi5200/Baari/actions/workflows/ci.yml)

Java 21 · Spring Boot 4 · PostgreSQL · Redis · Kafka

[**See it**](#see-it) · [**How it works**](#how-it-works) · [**Accuracy**](#how-accurate-is-the-estimate) · [**Tests**](#what-the-tests-prove) · [**Run it**](#run-it-locally-3-commands)

<img src="docs/images/journey.png" width="860" alt="A patient joins on their phone, gets a token, watches the wait shrink while the waiting-room TV moves on, and is called">

</div>

In many Indian clinics, patients wait one to two hours for a five-minute consultation without knowing
when they will be called. With Baari they scan a QR code, get a token and watch a live, honest estimate
on their phone, so they can step out and come back in time.

*Baari* is Hindi for "turn", as in *meri baari kab aayegi?* ("when will my turn come?").

## See it

| Reception runs the whole queue from one page | Patients follow it in English or Hindi, light or dark |
|---|---|
| <img src="docs/images/reception.png" alt="Reception page: call next, add a walk-in, and the expected time of every waiting patient"> | <img src="docs/images/languages.png" alt="The same token page on two phones, in English on a light screen and in Hindi on a dark one"> |

Patients can also start from the clinic's own page, which says which doctor treats what and when they are in:

<img src="docs/images/doctors.png" width="640" alt="The clinic's page: two doctors with their speciality, today's hours, the problems they treat and a button to get a token">

<sub>Real screens of the demo clinic, with made-up patients. The demo runs at three times real speed.</sub>

<details>
<summary><b>Everything each person can do</b></summary>

- **Patients** see which doctor treats which problem and when each one is in, on the clinic's own page. They
  scan a QR code (no app, no login), see the wait to expect before joining, get a token
  like `A-017`, and follow their position and a wait range that updates live. They can cancel. Pages
  and alerts are in English or Hindi. The clinic prints a QR poster for the door; for
  queues in rotating mode, the TV shows a QR code that changes every minute, so nobody can join from home.
- **Reception** starts from today's queues, and the page says what to do next. They open the
  day, add walk-ins (with a printed slip), mark priority (elderly, pregnant, disabled) and emergencies, and call,
  start, complete, mark no-shows and recall. They also keep doctors (what they treat, fee, hours, days off)
  and queues up to date.
- **Doctors** call their next patient. A queue can be served by one doctor or a pool of doctors.
- **The TV** shows "now serving" and the next tokens, updated instantly, the wait to expect for
  someone joining now, and the rotating join QR code.
- **Clinic admins** can do all of that, and manage staff logins, the clinic's details and its settings (grace period, limits, how
  early patients are called back), and see daily figures, the busiest hours and how accurate the
  estimates were.
- **Every staff user**, the platform admin included, can change their own password; their other
  sessions are logged out.

</details>

## What makes it interesting

- **Honest wait times.** A range learned from the clinic's own history, and scored against what really happened.
- **No mix-ups.** 200 people joining at once get the numbers 1 to 200. Two doctors never call the same patient.
- **Nothing gets lost.** If Kafka goes down, events wait in PostgreSQL and are delivered when it is back.
- **Live everywhere.** A call on one server reaches phones and TVs connected to another.
- **Light.** After the first visit a patient page downloads 2 KB. It keeps working when live updates are blocked, and even without JavaScript.
- **Private.** Phone numbers are encrypted, and names and phone numbers are deleted after 30 days.

## How it works

```mermaid
flowchart LR
    P[Patient phone] & R[Reception and doctor] & TV[Waiting-room TV] <--> C[Caddy]
    C <--> A1[Baari server 1] & A2[Baari server 2]
    A1 & A2 <--> PG[(PostgreSQL)] & RD[(Redis)] & K[(Kafka)]
```

PostgreSQL holds the queue, Redis carries live updates between the servers, and Kafka delivers events for
alerts and accuracy checks.

<details>
<summary><b>Full architecture diagram</b></summary>

```mermaid
flowchart LR
    subgraph Clients
        P[Patient phone]
        R[Reception / doctor console]
        TV[Waiting-room TV]
    end

    P & R & TV -- HTTPS, SSE --> C[Caddy<br/>TLS, load balancing]
    C --> A1[app instance 1]
    C --> A2[app instance 2]

    subgraph App[Spring Boot modular monolith]
        direction TB
        Q[queue<br/>tokens, state machine,<br/>next-token policy]
        E[eta<br/>estimators, projection,<br/>ML training]
        RT[realtime<br/>SSE snapshots]
        EV[events<br/>outbox relay]
        N[notification<br/>planner, dispatcher]
    end
    A1 -.- App
    A2 -.- App

    A1 & A2 --> PG[(PostgreSQL<br/>queue state, outbox,<br/>prediction log, models)]
    A1 & A2 <--> RD[(Redis<br/>sessions, rate limits,<br/>pub/sub fan-out)]
    A1 & A2 <--> K[(Kafka<br/>queue events, DLT)]
```

</details>

<details>
<summary><b>What happens when a patient is called</b></summary>

One deployable application, split into [Spring Modulith](https://spring.io/projects/spring-modulith)
modules (`clinic`, `identity`, `queue`, `eta`, `realtime`, `events`, `notification`, `web`) whose
boundaries are verified by a test. `queue` never calls `eta` or `notification`; it publishes events.

A queue change goes through these steps:
1. The change and an outbox row are written in one Postgres transaction.
2. The relay publishes the row to Kafka.
3. Idempotent consumers record the actual waits and plan notifications.
4. In parallel, the instance publishes the change on Redis.
5. Every instance rebuilds snapshots for its own open SSE streams.

The two app instances in production exist to prove that step 5 works. A stream held on one instance
receives a call made on the other, and CI checks this on every push.

</details>

<details>
<summary><b>The REST API, with an example</b></summary>

With the demo running, join the queue twice with the same key and get the same token (`201`, then `200`):

```bash
QUEUE=$(curl -s http://localhost/api/public/queues/sharma-clinic/dr-sharma | grep -o '"queueId":"[^"]*' | cut -d'"' -f4)
for i in 1 2; do
  curl -s -w ' %{http_code}\n' -X POST "http://localhost/api/public/queues/$QUEUE/tokens" \
    -H 'Content-Type: application/json' -H 'Idempotency-Key: 6f1f0c1e-5b7a-4c1c-9a55-0d7f3b9a2c11' \
    -d '{"name":"Asha","visitType":"NEW","consentVersion":"v1"}'
done
```

| | |
|---|---|
| Patients (`/api/public`) | queue info, join, token, live stream (SSE), cancel. No login: the secret code in the link is the key |
| Staff (`/api/staff`) | open, pause and close the day, board, live stream, walk-in, call next, start, complete, no-show, recall, priority. Session and CSRF token |
| Errors | RFC 9457 problem details, for example `409` with `"type": "https://baari.app/problems/already-in-queue"` |

Every endpoint is listed in [`docs/PLAN.md`, Appendix A](docs/PLAN.md#appendix-a--rest-api).

</details>

<details>
<summary><b>Key design decisions, and why</b></summary>

Each decision has an ADR in [`docs/adr/`](docs/adr):

| Decision | Why | ADR |
|---|---|---|
| Token numbers come from a counter row per queue day, taken under its row lock | A database sequence leaves gaps on rollback; a row lock gives gap-free, per-day numbers | [0003](docs/adr/0003-queue-day-counter-row.md) |
| Call-next is serialized by the same row lock, not `SKIP LOCKED` | `SKIP LOCKED` would let two doctors skip the patient who should be next; the queue is short, so one lock is cheap | [0004](docs/adr/0004-serialize-call-next.md) |
| Every press of "Call next" carries an idempotency key | A double click or a retry on a bad network must not call a second patient | [0024](docs/adr/0024-call-next-idempotency-key.md) |
| Transactional outbox, relay to Kafka, dedup table in consumers | No event is lost if Kafka is down and no side effect happens twice if one is redelivered | [0005](docs/adr/0005-transactional-outbox.md), [0011](docs/adr/0011-outbox-relay-kafka-consumers-and-notifications.md) |
| One instance relays at a time, under a PostgreSQL advisory lock | With `SKIP LOCKED`, a second instance could send "completed" before "started" | [0023](docs/adr/0023-outbox-order.md) |
| Staff sessions in Redis rather than JWT | Server-rendered app; logout and disabling a user take effect immediately | [0007](docs/adr/0007-sessions-over-jwt.md) |
| SSE with full snapshots, fanned out over Redis pub/sub | One-way updates need no WebSocket; snapshots make a missed message harmless | [0008](docs/adr/0008-sse-live-updates-redis-fanout.md) |
| The ETA reuses the real next-token policy to project the queue | The predicted order is always the order in which patients will actually be called | [0010](docs/adr/0010-eta-v1-rolling-stats-projection-and-prediction-log.md) |
| Every model is backtested against a simple average on later days | An estimate is only worth showing if it beats "6 minutes per patient" | [0012](docs/adr/0012-simulator-backtest-and-range-calibration.md), [0013](docs/adr/0013-ml-consultation-length-model.md) |
| Rate limits in Redis, CSP with nonces, actuator on a private port | Hardening before going public | [0014](docs/adr/0014-hardening-limits-headers-actuator.md) |
| Two app instances behind Caddy, demo traffic from an external driver, first admin from the environment | Proves the fan-out on real instances; the app has no demo mode and no public setup page | [0015](docs/adr/0015-production-stack-and-demo-driver.md), [0016](docs/adr/0016-platform-admin-bootstrap.md) |
| QR codes drawn as SVG from ZXing core, inline on the poster, a same-origin image on the TV | Sharp when printed, no change to the strict CSP, follows the rotating link | [0017](docs/adr/0017-qr-codes-as-svg-with-zxing-core.md) |

</details>

## How accurate is the estimate?

Replayed on 14 simulated clinic days, **67% of the ranges shown held the actual wait**, up from 44% with a
flat 6 minutes per patient. The average error fell from 8.4 to 7.3 minutes.

<details>
<summary><b>All models compared, and what the numbers mean</b></summary>

The estimate is the predicted wait until the consultation starts, shown as a range. The backtest
replays 14 simulated clinic days through the real projection code. Each estimator only sees history
from before the day it predicts. Predictions are scored at the points where the app makes them: when
the patient joins, and at 10, 5, 3 and 1 places to go.

| Estimator | Wait MAE | p90 error | Range shown to patients holds the actual wait |
|---|---:|---:|---:|
| Default (6 min per patient) | 8.4 min | 20.9 min | 44% |
| Rolling per-doctor statistics | 7.3 min | 17.5 min | 49% |
| Rolling + nightly range calibration (**served**) | 7.3 min | 17.5 min | **67%** (target 60 to 70%) |
| ML, linear model of consultation length (Tribuo) | 7.2 min | 17.1 min | 49% |
| ML, regression tree (Tribuo) | 7.3 min | 17.7 min | 49% |

Interpretation:
- **Rolling statistics cut the error by 13%** compared with the default.
- **Calibration makes the range honest.** It widens the range every night until about two-thirds of
  actual waits fall inside it.
- **The ML models tie with Rolling on simulated data**, so they are not promoted. A model replaces the
  current one only if it is 5% better on held-out days. The pipeline (nightly training, promotion,
  serving, fallback) runs, and real clinic data will show whether ML is worth it.
- **A wait before the doctor arrives is counted from their start time** (weekly hours per doctor). For
  patients who join that early, the error falls from 27.9 to 17.6 minutes.
- **All estimates still lean short**; doctors who start late are one reason, and that is not modelled.
  Full report: [`docs/eta-evaluation.md`](docs/eta-evaluation.md).

</details>

## What the tests prove

Race conditions are tested against a real PostgreSQL, with the competing requests started together on purpose.

<details>
<summary><b>Each guarantee and its test</b></summary>

All of these are integration tests against real PostgreSQL in Testcontainers (no H2). The tests
start the competing requests together on purpose (`Race` helper).

| Guarantee | Test |
|---|---|
| 200 simultaneous joins get the numbers 1 to 200, no gaps, no duplicates | `TokenServiceIT.twoHundredConcurrentJoinsGetNumbersOneToTwoHundred` |
| 50 retries with the same idempotency key create one token | `TokenServiceIT.fiftyRequestsWithTheSameKeyMakeOneToken` |
| One phone has at most one active token per queue, even when racing | `TokenServiceIT.samePhoneWithDifferentKeysGetsOneActiveToken` |
| Joins racing with closing the day never leave a waiting token in a closed day | `TokenServiceIT.joinsRacingWithCloseNeverLeaveAWaitingTokenInAClosedDay` |
| Two doctors calling at once never get the same patient | `TokenActionServiceIT.twoDoctorsCallingAtOnceNeverGetTheSamePatient` |
| Start and no-show at the same moment: exactly one wins | `TokenActionServiceIT.startAndNoShowAtOnceOnlyOneWins` |
| A double-clicked "complete" completes once | `TokenActionServiceIT.aDoubleClickedCompleteCompletesOnce` |
| The same "call next" request sent twice at once calls one patient | `TokenActionServiceIT.theSameRequestTwiceAtOnceCallsOnePatient` |
| Disabling a user ends their open sessions at once | `StaffLoginIT.disablingAUserEndsTheirOpenSessionsAndNobodyElses` |
| Concurrent "open day" requests create one day | `QueueDayServiceIT.concurrentOpensCreateExactlyOneDay` |
| Events written while Kafka is down are delivered when it returns | `OutboxRelayIT.rowsWrittenWhileKafkaIsDownAreDeliveredWhenItReturns` |
| Two relays never send the events of a day out of order | `OutboxRelayIT.aSecondRelaySendsNothingWhileTheFirstIsStillSending` |
| A redelivered event has its side effect once; a poison message goes to the dead-letter topic | `OutboxRelayIT`, `NotificationIT` |
| A live update reaches a stream held on another instance | [`ops/check-fanout.sh`](ops/check-fanout.sh), run by CI against the production stack |

The token state machine and the next-token policy are pure classes with 100% branch coverage,
enforced by JaCoCo. Under load, a k6 test sent 300 patients joining and holding live streams while
staff called every 20 s: join p95 was 73 ms, there were no errors, and numbering was gap-free
([`load/`](load), ADR 0014).

</details>

## Run it locally (3 commands)

You need Docker with Compose. Ports 80 and 443 must be free.

```bash
git clone https://github.com/Rishi5200/Baari.git && cd Baari
docker compose -f ops/docker-compose.prod.yml --env-file ops/demo.env up -d --build --wait
open http://localhost/login     # Windows: start http://localhost/login · Linux: xdg-open
```

Then join as a patient at http://localhost/j/sharma-clinic/dr-sharma, or log in as `reception` to run the queue.
Passwords are in [`application-dev.yml`](baari-app/src/main/resources/application-dev.yml).

<details>
<summary><b>More to try, phones on your Wi-Fi, and stopping it</b></summary>

This starts the production stack with a seeded demo clinic and a simulated reception desk that keeps
the "Dr. Sharma" queue moving (3x real speed):
- two app instances;
- Caddy;
- PostgreSQL, Redis and Kafka;
- the nightly backup job.

The demo logins and their passwords are in
[`application-dev.yml`](baari-app/src/main/resources/application-dev.yml). They are public, local-only values.

Things to try:
- **Join as a patient:** http://localhost/j/sharma-clinic/dr-sharma
- **Run the queue:** log in as `reception` or `dr-sharma`.
- **See the TV board:** open `http://localhost/display/<queueId>?key=dev-display-key`, taking the
  `queueId` from http://localhost/api/public/queues/sharma-clinic/dr-sharma. A real queue's display
  key is shown once, when the queue is created.
- **Check the cross-instance updates:** `sh ops/check-fanout.sh`

To let **phones on the same Wi-Fi** join by scanning the QR code, add `--env-file ops/lan.env` after
`--env-file ops/demo.env` in the start command. Then open `http://<your computer's Wi-Fi address>` instead
of `localhost`, log in as `sharma-admin` and open a queue's poster: its QR code uses the address in the
browser. The demo logins are public, so do this only on a network you trust.

Stop it with `docker compose -f ops/docker-compose.prod.yml --env-file ops/demo.env down -v`.

</details>

<details>
<summary><b>Development</b></summary>

```bash
docker compose -f ops/docker-compose.yml up -d                              # postgres, redis, kafka, prometheus, grafana
./mvnw -pl baari-app spring-boot:run -Dspring-boot.run.profiles=dev         # app on :8080, actuator on :8086
./mvnw verify                                                               # format check, unit and integration tests (needs Docker)
```

More commands, including the simulator, backtest and load test, are in [`docs/COMMANDS.md`](docs/COMMANDS.md).
Grafana runs at http://localhost:3000 with the provisioned "Baari overview" dashboard.

</details>

<details>
<summary><b>Deploying on a server</b></summary>

To deploy on one VM with a domain:
1. Copy [`ops/prod.env.example`](ops/prod.env.example) to `ops/.env` and fill in the domain, the
   database password, the encryption keys and your platform admin login.
2. Run `docker compose -f ops/docker-compose.prod.yml --env-file ops/.env up -d --build`. For an update, run `build --pull --no-cache` first to get the latest security fixes.
3. Log in at `/login` as the platform admin (created on the first start), add the clinic and its
   first admin under **Clinics**; the clinic admin then adds doctors, queues and staff. The platform
   admin can change their password later under **Change password**.

Caddy gets the HTTPS certificate. Only Caddy publishes ports; the actuator stays on the internal
network. Nightly `pg_dump` files land in `BAARI_BACKUP_DIR` and should be copied off the machine.

</details>

<details>
<summary><b>Telegram alerts</b></summary>

Telegram alerts (optional): patients tap "Get alerts on Telegram" on their token page, press Start once in
Telegram (its rule: a bot may not write first), and are told when to come back and when it is their turn.
On a computer, the page shows a QR code that opens the chat on the phone. Create a bot with @BotFather and set `BAARI_TELEGRAM_TOKEN`; no
public address is needed ([ADR 0022](docs/adr/0022-telegram-by-long-polling.md)).

</details>

## More

<details>
<summary><b>Tech stack</b></summary>

| | |
|---|---|
| Language, framework | Java 21 (records, sealed types, pattern matching, virtual threads), Spring Boot 4.2, Spring Modulith |
| Data | PostgreSQL 17, Flyway, Spring Data JPA and `JdbcClient` for the hot paths |
| Messaging, cache | Kafka (KRaft) with a transactional outbox; Redis for sessions, rate limits (Bucket4j) and pub/sub |
| UI | Server-rendered Thymeleaf, small vanilla JS, Server-Sent Events, English and Hindi; QR codes drawn as SVG from ZXing core ([ADR 0017](docs/adr/0017-qr-codes-as-svg-with-zxing-core.md)) |
| ML | Tribuo (linear SGD and CART regression), nightly training with promotion by backtest |
| Tests | JUnit 6, AssertJ, Testcontainers 2 (PostgreSQL, Redis, Kafka), Spring Modulith `verify()`, k6 |
| Ops | Docker (layered jar, non-root), Compose, Caddy, Prometheus, Grafana, GitHub Actions, Dependabot |

</details>

<details>
<summary><b>Privacy and security</b></summary>

- Phone numbers are encrypted at rest with AES-256-GCM and looked up by an HMAC.
- Telegram chat ids are encrypted too, and are stored only if the patient asks for alerts.
- Names, phones and chat ids are deleted after 30 days. The nightly backups are kept for 14 days, so a
  copy can exist for up to 14 days longer.
- Logs never contain patient data.
- Every staff request is checked twice: the role at the address, and the clinic and doctor in the service.
  Another clinic's data answers "not found".
- Five wrong passwords lock a login for 15 minutes, but strangers can't lock the front desk's own computer.
- The app was reviewed and attacked on a local copy, and the container images were checked for known holes.
  What was found, fixed and knowingly accepted is written down
  ([0029](docs/adr/0029-security-review.md), [0030](docs/adr/0030-locks-phone-numbers-and-images.md)).

</details>

<details>
<summary><b>Future work</b></summary>

- **SMS alerts.** The channel is a stub: Indian providers require each message template to be registered first.
- **A real-clinic pilot,** to retrain on real data and publish the real accuracy numbers.
- **Learning how late each doctor usually starts,** on top of the weekly hours.
- **WhatsApp notifications, appointments mixed with walk-ins, and ABDM Scan & Share** for patient
  registration with India's health ID.

</details>

## License

[MIT](LICENSE)
