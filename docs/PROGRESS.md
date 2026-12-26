# Progress log

Update this file at the end of every work session.

## Current phase
Phase 9 — Deploy & README: everything that can be done without a server is built and checked locally (2026-11-21). Open: the public deploy (needs a VM and a domain) and the live link in the README. README visuals done on 2026-12-24: an animated patient journey and two screens in `docs/images/`, recorded from the demo; the long sections are folded. Phases 0 to 8 are complete and tagged; Phase 5 was finished last, on 2026-12-24, with the Telegram alerts.

## Phase 4 plan (all built, 2026-11-20)
1. [x] Queue read models for ETA: `QueueLiveState`, `TokenLocator`, `ServiceSample`/`ServiceHistory` (queue module, no patient details); `EventLog.publish` also publishes the domain event in-process
2. [x] Pure classes in the new `eta` module: `Distribution`, `ServiceContext`, `ServiceTimeEstimator`, `DefaultEstimator`, `RollingStatsEstimator`, `QueueProjector`, `EtaSmoother`, `EtaDisplay`; 61 unit tests (hand-computed examples); added to the 100% branch rule
3. [x] `EtaService` (estimator choice, projection cache, per-patient hysteresis), `PredictionLog` (JOIN and position milestones, actual waits, metrics `baari.eta.abs_error.seconds` and `baari.eta.in_range`), migration `V4__eta_prediction.sql`
4. [x] Wired in: patient token page and stream show "Your turn in about 10–15 minutes" (English and Hindi), staff console shows "Expected 10:25 (in about 12 min)" per waiting patient
5. [x] ADR 0010; `EtaIT` (17), two new `LivePagesIT` tests, console and stream assertions

## Phase 4 "Done when"
- [x] Token page shows a range that updates as the queue moves, without jitter: `EtaIT.thePatientPageStaysCorrectWhenSomeoneAheadLeaves`, `EtaIT.theRangeDoesNotJitterAsTimePassesWithoutRealChange`, `EtaSmootherTest` (one test per rule)
- [x] With a seeded history, Rolling is used instead of Default: `EtaIT.onceTheClinicHasTwentyFinishedConsultationsRollingIsUsedInstead` asserts the estimator name (19 consultations: DEFAULT, 20: ROLLING)
- [x] `eta_prediction.actual_wait_s` filled correctly: `EtaIT.theActualWaitIsFilledInWhenTheConsultationStarts` (join, 12 minutes, call, start: 720 s) and `EtaIT.aPredictionThatWasRightCountsAsInRange`. This is not the `JourneysIT` J1 test itself; it is a dedicated test of the same flow.

Phase 4 notes and known gaps (all in ADR 0010):
- Not modelled yet: late start (session start: built 2026-12-24, ADR 0020), a learned transition gap (fixed 30 s), a learned no-show rate (fixed 0), the nightly calibration factor (fixed 1.0). Phase 6 backtesting decides which to add.
- Smoothing state is in memory per instance (a patient moving between instances may briefly see a fresh range).
- The plain REST `GET /api/public/tokens/{code}` has no ETA; only the page and the stream do.
- The typical wait on the join page and the TV was built later (2026-12-23).
- The ETA JavaScript (token page and console) has no automated tests; the server side of the same text is tested.

## Phase 3 plan (all built, 2026-11-14)
1. [x] Live-update plumbing: `QueueChanged` event from `EventLog`, `realtime` module (`SseHub` with coalescing, heartbeat, cleanup, gauges; `RedisFanOut`; `StreamApi`), ADR 0008
2. [x] Patient pages: join `/j/{clinic}/{queue}` (idempotency key, consent, no session), token `/t/{code}` (live, "your turn" overlay with vibration and sound, cancel)
3. [x] Staff console `/staff/queues/{id}` (live board, call next, start/complete/no-show/recall/priority/cancel, walk-in, day controls, keyboard N and C)
4. [x] TV display `/display/{queueId}?key=` (codes and room only) and poster print view `/admin/queues/{id}/poster`
5. [x] English and Hindi (`messages*.properties`, `?lang=hi`, cookie)
6. [x] Tests: `SseHubTest` (7), `StreamIT` (6, real HTTP and Redis), `LivePagesIT` (20)

## Phase 3 "Done when"
- [x] Patient page updates within 1 s of staff clicking "Call next": `StreamIT` asserts under 1000 ms (typically ~250 ms); real browsers measured about 470 ms click to update (2026-11-14)
- [x] Cross-instance SSE test passes: `StreamIT.aMessageFromAnotherInstanceReachesThisInstancesStream` (publishes straight to Redis, as a second instance would)
- [x] Killing the network and reconnecting restores the correct state (checked by hand 2026-11-20 on the dev stack, port 8081). The built-in browser has no offline switch, so the drop was simulated: closed the live `EventSource` and fired its error handler. The "Connection lost" banner showed, the token was called from the console (A-001 became CALLED), and about 5 s later the page reconnected itself, showed "It is your turn" and hid the banner. This exercises the CLOSED-then-retry path. The browser's own back-off and the `online` event path were not exercised by a real network cut.
- [x] TV display shows no patient names: `StreamIT.displayStreamNeedsTheKeyAndShowsNoNames`, `LivePagesIT.displayPageNeedsTheKeyAndShowsNoPatientNames`

Phase 3 notes:
- No QR image yet in this phase: the poster showed the join URL as text. QR codes came on 2026-11-22 (ADR 0017).
- htmx not used (needs a vendored script); vanilla `fetch()` instead, see ADR 0008.
- Predicted start time per waiting patient was built in Phase 4; the typical wait on the join page came later (2026-12-23).
- Telegram alerts button on the token page is Phase 5.
- Console, token and TV JavaScript has no automated tests; checked by hand in a browser on the dev stack (login, open day, walk-in with `<b>` in the name rendered as text, call next, start, complete, live token page in Hindi).

## Phase 2 plan (7 tasks)
1. [x] `TokenStateMachine` + every status × command test + JaCoCo 100% branch rule
2. [x] `NextTokenPolicy` + §5 tests (incl. 1,000 random queues) + projection + recall sort key
3. [x] `common.crypto`: phone normalisation, AES-GCM, HMAC hash, `Masking.phone()`, JPA converter, keys from config
4. [x] V3 migration (queue_day, token, token_event, outbox_event) + `QueueDayService`
5. [x] `TokenService` join / walk-in + concurrency tests 1, 2, 3, 6
6. [x] Staff transitions (call-next row lock, start, complete, no-show, recall, cancel, priority) + tests 4, 5
7. [x] REST APIs (Appendix A) + journeys J1–J7 + ADRs 0003–0005

## Phase 2 "Done when"
- [x] All six concurrency tests in §6.4 pass, repeated 5×: `TokenServiceIT` (1, 2, 3, 6), `TokenActionServiceIT` (4, 5)
- [x] Journeys J1–J7 pass as API-level integration tests (ETA null; J1's "3 ahead" notification is Phase 5, J7's two-server projection is Phase 4): `JourneysIT`
- [x] State machine and policy have 100% branch coverage: JaCoCo rule passed in the full `./mvnw verify` (2026-11-14)

Defaults agreed at the start of Phase 2: global `baari.queue.*` settings only; rate limits and rotating-QR checks stay in Phase 8; ETA fields null until Phase 4; doctors act only on queues they're assigned to; POOL call-next needs a doctor; crypto keys from env vars, fixed placeholders in dev/test; concurrency tests use `@RepeatedTest(5)`.

## Phase 1 "Done when"
- [x] Login/logout works; wrong password ×5 locks for 15 min: `StaffLoginIT` (MutableClock moves past the lock)
- [x] Tenant isolation matrix: clinic B admin → 404 on every clinic A doctor/queue/staff endpoint, nothing changed: `AdminPagesIT`, plus service level in `ClinicAdminServicesIT`
- [x] DOCTOR cannot manage staff; RECEPTIONIST cannot manage doctors (403): `AdminPagesIT`

## Done
### Phase 1
- Flyway `V2__doctors_staff_queues.sql` (doctor, staff_user, service_queue, queue_doctor as in PLAN §7)
- `clinic` module: JPA entities in `internal`, clinic-scoped repositories, public read-model records; `AssignedIdEntity` (Persistable) in `common`
- Admin services: `ClinicAdminService` (platform admin creates a clinic + its first CLINIC_ADMIN), `DoctorAdminService`, `QueueAdminService` (display key returned once, stored as SHA-256; 256-bit QR secret), `StaffAdminService`; role checks in `Permissions`
- Common errors: NotFound (404) / Forbidden (403) / Duplicate (409) / InvalidRequest (400); service Bean Validation → 400 without echoing values
- `identity`: Spring Security form login, BCrypt(12), CSRF, Redis sessions (Spring Session, 12 h idle), lockout (`LoginAttempts`: Redis counter, lock end from injected Clock), `TenantContext` + `StaffPrincipal` argument resolver; URL role rules on top of service checks
- Dev seed (`DevSeed`, dev profile only, idempotent): Sharma Clinic, Chandigarh; Dr. Rajesh Sharma, Dr. Neha Gill; queues `dr-sharma` (SINGLE) and `general` (POOL); one login per role (credentials in `application-dev.yml`)
- Thymeleaf admin pages with a fragment-based layout: doctors, queues, staff, platform clinics; HTML error page
- ADR 0007 (sessions over JWT)

### Phase 0
- Parent POM (Java 21, Boot 4.1.2, Modulith 2.1.2, Spotless, JaCoCo, Surefire/Failsafe), modules `baari-app` + `baari-simulator`, wrapper
- App skeleton, Flyway V1, test infra (`MutableClock`, `AbstractIntegrationTest`), compose stack, CI, ADR 0001. Tagged `phase-0`, CI green.

## Verified locally (2026-11-20, after Phase 4)
- `./mvnw verify`: BUILD SUCCESS. 252 unit tests (incl. `ModularityTest`), 205 integration tests, Spotless clean, JaCoCo 100% branch rule met (now also covers the pure `eta` classes)
- A first full run failed: `TokenServiceIT.twoHundredConcurrentJoins...` timed out at the 30 s connection-pool limit. Cause: the ETA listener wrote in a new transaction after commit, which needs a second connection while the first is held. Fixed by moving the prediction log to a background lane (ADR 0010, decision 10); a second run failed the 100% rule on one branch in `QueueProjector`, fixed; third run green
- By hand in the browser on the dev stack (port 8081): token page showed "Your turn in about 15–25 minutes" and the console "Expected 06:02 PM (in about 7 min)" per waiting patient. Hindi and the stream text are covered by `LivePagesIT`

## Verified locally (2026-11-14, after Phase 3)
- `./mvnw verify`: BUILD SUCCESS. 191 unit tests (incl. `ModularityTest`), 186 integration tests, Spotless clean, JaCoCo rule met
- Phase 2: full verify green and CI green on `72f1725`; tagged `phase-2`

## Verified locally (2026-11-14, Phase 2)
- `./mvnw verify`: BUILD SUCCESS. 32 unit tests, 55 integration tests, Modulith verify
- Dev profile on the compose stack: seed runs once, seeded receptionist and clinic admin log in through the real form, session stored in Redis, admin pages render with seeded data

## CI
- Phase 1, `fe18fa1`: success. https://github.com/Rishi5200/Baari/actions/runs/43584766134
- Phase 0, `481a419`: success. https://github.com/Rishi5200/Baari/actions/runs/43581592618

## Bugs found and fixed while verifying
- Boot 4 ignores the old property `spring.session.redis.namespace`; the right one is `spring.session.data.redis.namespace`. Sessions were silently using the default key prefix; the session test now checks the keys exist.

## Phase 5 (complete, 2026-12-24)
- ADR 0011. Built and tested: `events` (OutboxRelay, ProcessedEvents, topics, DLT error handler; `OutboxRelayIT` incl. Kafka paused during writes, duplicate delivery, poison message), `notification` (planner, dispatcher with retries, LogChannel, SmsChannel stub; `NotificationIT` 6 tests), `EtaActualsRecorder` replacing the in-process actuals listener.
- Full `./mvnw verify` green (215 integration tests, Spotless, JaCoCo). Tests: Kafka listeners are off by default (`src/test/resources/application.properties`); EtaIT, NotificationIT and OutboxRelayIT turn them on with their own `baari.events.group-prefix`, because cached contexts would otherwise share consumer groups.
- Finished later: a language per token (V8, 2026-12-23), Telegram alerts by long polling and the check with a real bot (ADR 0022, 2026-12-24).

## Phase 6 (started 2026-11-20)
- [x] `baari-simulator`: discrete-event `DaySimulation` (per doctor and session, lognormal service times, hour and fatigue effects, late start, Poisson arrivals by hour, no-shows, same next-patient rules as the queue), hand-written `Json` reader (no new dependency), `generate` command writing `tokens.csv`, `sim/demo-clinic.json`. `SimulatorTest` (9) covers determinism by seed. 60 demo days: about 121 patients a day, median wait 31 min, p90 93 min.
- [x] `com.baari.eta.Backtest` (pure, no Spring): `java -cp baari-app/target/classes com.baari.eta.Backtest --tokens build/sim/tokens.csv --out docs/eta-evaluation.md`. Replays the newest 14 of 60 days through the real `QueueProjector` at the production triggers; Rolling only sees earlier days. `BacktestTest` (4). Result: Rolling MAE 7.4 min vs Default 8.6 (13% lower), but both cover only about 45% against the 60% target and lean short. Gaps: late start, fatigue, no-show allowance, calibration. Full verify green (215 ITs + 9 simulator tests).
- [x] Range calibration (PLAN 8.5, ADR 0012): pure `RangeCalibration` (+0.1 or -0.1 per night toward 60 to 70%, within 1.0 to 2.5, needs 50 scored predictions), `CalibrationStore` nightly job (02:45 UTC, last 14 days of `eta_prediction`, one step per clinic per day even with several instances), table `eta_calibration` (V6), used by `EtaService`. Backtest variant ROLLING+CALIBRATION: coverage 66%, mean error unchanged. No-show allowance tried and rejected (made the error worse). `RangeCalibrationTest` (7), 4 new EtaIT tests.
- [x] History import: `sim/import-history.sql` (plain SQL) + `sim/import-history.psql` (`\copy` wrapper), `ImportHistoryIT` (4). Demo doctors renamed in `sim/demo-clinic.json` to match the dev seed. Imported into the local dev database: 118 days, 7,070 tokens for `sharma-clinic` (2 days already existed and were skipped; a rerun loads nothing).
- [x] `drive` command (a live day against a running app): built in Phase 9.
- Known gap (ADR 0012): estimates lean short, mostly at JOIN. Joins before the doctor arrives are handled since 2026-12-24 (doctors' hours, ADR 0020); late session starts are still not modelled.

## Phase 7 (2026-11-21, ADR 0013)
- [x] Tribuo 4.3.2 (regression SGD and tree) works with Boot's protobuf 4.x: trained, serialized, reloaded.
- [x] `ServiceContext` carries priority, weekday, place and time in the doctor's session, queue length; `Sessions` (90-minute pause rule, no timetable) shared by training and the projector; `EtaService` passes each doctor's session.
- [x] `TrainingExamples` (features as at the consultation start; `TrainingExamplesTest` proves later events change nothing), `ServiceFeatures`, `ServiceTimeModel` (log target, smearing, residual range, protobuf artifact), `ModelTrainer` (LINEAR_SGD, CART), `MlEstimator` with per-prediction fallback. `ServiceTimeModelTest`.
- [x] `WaitReplay` extracted from the backtest; `HistoricalToken` + `ServiceHistory.tokens` in queue.
- [x] `ml_model` (V7, one champion per clinic by partial unique index), `MlModelStore`, `MlTraining` (hourly cron, trains at 02:30 clinic time; D-60..D-8 train, D-7..D-1 test; promote only on 5% better wait error than champion or Rolling), champion used by `EtaService` (reloaded only when the champion changes; corrupt artifact -> ALERT log, `baari.eta.ml.load_failures`, Rolling). `MlTrainingIT` (6).
- [x] `/admin/accuracy` (clinic admin): live MAE and coverage per estimator over 14 days, calibration factor, no-show rate, model history, "Train now". `AdminPagesIT` +2.
- [x] Backtest: ML candidates tie Rolling on the simulated clinic (7.4 min wait error; consultation length 2.59 / 2.64 vs 2.61 min), so the 5% rule keeps Rolling. The simulator's lognormal noise around per-doctor, per-hour medians leaves little for a model to learn; `MlTrainingIT` shows promotion when length depends on session position.
- Backtest now runs with `./mvnw -pl baari-app compile exec:java -Dexec.args="--tokens build/sim/tokens.csv --out docs/eta-evaluation.md"`.

## Phase 8 (2026-11-21, ADR 0014)
- [x] Per-IP rate limits (Bucket4j + Redis filter): join 10/min, token page 60/min, login 10/min (join and page raised on 2026-12-24, ADR 0014); 429 + Retry-After; off in tests, `RateLimitIT` (3).
- [x] Per-phone limit: 3 QR joins per queue per day (`TooManyJoinsException`, 429); `TokenServiceIT` case.
- [x] Join form honeypot + 1.5 s minimum fill time; `LivePagesIT` case.
- [x] CSP with per-request nonce, Referrer-Policy, Permissions-Policy (`SecurityHeadersFilter`); poster print button moved to `print.js`.
- [x] Actuator on management port 8086 (`BAARI_MANAGEMENT_PORT`), not on the public port; `ApplicationSmokeIT` checks both and the headers.
- [x] Last-admin guard (ADR 0009 item 1), row-locked; `ClinicAdminServicesIT` cases.
- [x] Rotating QR: signed minute windows, current and previous accepted, TV shows and refreshes the link; `RotatingQrTest`, `RotatingQrAndRetentionIT` (old window rejected).
- [x] PII retention job (30 days, batches, `PiiPurged` -> notification deletes Telegram links); test: PII nulled, timings intact.
- [x] JSON logs in prod (ECS) with clinicId/staffUserId/queueDayId MDC; metrics `baari.tokens.issued`, `baari.wait.actual.seconds`; HTTP latency histogram.
- [x] Grafana dashboard (`ops/grafana/dashboards/baari.json`, from `ops/grafana/make_dashboard.py`), provisioned, anonymous read in dev; Prometheus v3.16.0 and Grafana 13.3.0 pinned; screenshot `docs/images/grafana-dashboard.png`.
- [x] k6 `load/join-and-poll.js` (300 patients over 2 min holding SSE, staff call every 20 s): first run exposed unbounded SSE fan-out (join p95 21 s, 15 errors); fixed (one flush per queue, 4 snapshot permits); rerun join p95 73 ms, 0 errors, 300/300; `load/verify-numbering.sql` ok (1..598).
- [x] Fixed an estimator-cache race found by the full build (generation per clinic).
- Left for later: QR image on the TV and poster (built 2026-11-22, ADR 0017). OWASP dependency check / Dependabot in CI (PLAN 9.5) moves to Phase 9 with the deploy pipeline.

## Phase 9 (2026-11-21, ADR 0015)
- [x] Multi-stage `Dockerfile` (Temurin 21 JRE, non-root `baari` user, layered jar; second target `driver`); `.dockerignore`. App image 695 MB.
- [x] `ops/docker-compose.prod.yml` (project `baari-prod`): app1 + app2, Caddy (only public ports 80/443), postgres, redis, kafka, nightly backup sidecar, optional `driver` (profile `demo`); `ops/Caddyfile`, `ops/backup.sh`, `ops/prod.env.example`, `ops/demo.env` (local demo: profiles `prod,dev`).
- [x] Checked locally on the prod stack: both instances healthy, demo clinic seeded once; actuator 404 through Caddy; CSP and headers present; SSE through Caddy unbuffered; spoofed `X-Forwarded-For` does not dodge the login limit (429 after 10); `backup.sh once` wrote a 40 KB dump; TV board and join page work through Caddy with no console errors.
- [x] Cross-instance fan-out on real instances: `ops/check-fanout.sh` holds a patient stream on app1, the doctor calls on app2, app1's stream gets CALLED (passes repeatedly, with the driver running).
- [x] Demo activity: `SimulatorMain drive` plays reception and doctor through the staff API (`DrivePolicy` pure + `LiveDriver` HTTP, JDK only); `DrivePolicyTest` (14). Ran against the stack at speed 10 and in compose at speed 3.
- [x] CI job `prod-stack`: builds images, `up --wait`, fan-out check, smoke checks through Caddy, backup; `.github/dependabot.yml` (maven, actions, docker, docker-compose; weekly, minor/patch grouped).
- [x] README: problem, architecture (Mermaid), decisions with ADR links, ETA accuracy table, concurrency guarantees with test names, 3-command local run, deploy steps, stack, future work.
- [x] First platform admin on a real server (ADR 0016): `PlatformAdminBootstrap` creates it from `BAARI_ADMIN_USERNAME`/`BAARI_ADMIN_PASSWORD` if the username does not exist; `PlatformAdminBootstrapIT` (4). Before this a fresh production database had no login. Checked on the stack with only the `prod` profile and a fresh database: admin created once, password not in logs, dev logins rejected, clinic created through the admin pages.
- [ ] Public URL over HTTPS with the demo clinic and driver: needs a VM and a domain. Steps are in the README "Deploying" section: fill `ops/.env`, start, log in as the platform admin, create the clinic, its doctors, queues and a receptionist (the dev profile must not be used there).
- [x] README visuals (2026-12-24). The live link follows the deploy.
- [x] "A stranger can run it locally with 3 commands": works here, and CI's `prod-stack` job ran the same compose command on a clean GitHub runner, green on the first run (commit 72ea64f): stack healthy, fan-out check, smoke checks, backup.

## Small features (2026-11-22)
- [x] Scannable QR codes (ADR 0017): `com.google.zxing:core` 3.5.4 only. Pure `common.QrCode` (error correction M, 4-module quiet zone, 1 to 512 characters, SVG with no inline styles); the poster inlines the SVG; the TV shows `<img>` from `/api/display/queues/{id}/join-qr.svg?key=` (rotating queues only, `no-store`) and `display.js` swaps it when the window number changes. `QrCodeTest` (12, decodes with ZXing's reader), `QrImagesIT` (4, poster and TV, including a window change). Browser check on the dev app (port 8081): screenshots of the poster and of the TV before and after a rotation decode to exactly the printed link; no console errors under the CSP.
- [x] Change your own password, any role including the platform admin (ADR 0016 updated): `/account/password` linked in the top bar, `OwnPasswordService` in `clinic` (current password, 8 to 72 characters, always the caller's own account). A wrong current password publishes `OwnPasswordCheckFailed`; `identity` counts it as a failed login, and the fifth locks the login and ends all of the user's sessions. After a change, `StaffPasswordChanged` (after commit) ends the user's other sessions; Spring Session now uses the indexed Redis repository to find them. English and Hindi texts. `OwnPasswordServiceIT` (7), `AccountPagesIT` (8, real logins, CSRF, two sessions). Browser check on the dev app: wrong current password shows the form error; a change logged out a second (curl) session while the browser stayed in; password changed back. Full `./mvnw verify` green: 309 unit, 267 integration, 23 simulator tests.

- [x] Doctors' weekly hours (2026-12-24, ADR 0020; patients may join before the doctor arrives, and their wait counts from the start time): up to two sessions per weekday on the doctor form (`WorkingHours`, V9), `DoctorPresence` (pure, 100% branch rule), `QueueProjector` counts from the start time, "The doctor starts at 9:30 am" on the join page, token page and TV (English, Hindi), come-back alerts due 20 minutes before the start, live pages refreshed once a minute in a quiet queue. Backtest option `--sessions 09:30-13:30,17:00-20:00`; early joiners' error 27.9 to 17.6 min.
- [x] The demo's 42% "inside the estimate" (2026-12-24, ADR 0021): the score used the exact range, not the rounded one patients read (63% by that), and the nightly calibration had never run because the demo is off at 02:45 UTC. Now `eta_prediction.in_shown_range` (V10, `EtaDisplay.holds`) is used everywhere, and calibration also runs at startup, still once a day. Backtest: 67% overall, 65% on joining.
- [x] PII retention also runs at startup (2026-12-24), so a machine that is off at night still deletes names and phones after 30 days. `RotatingQrAndRetentionIT`: made up at startup, not before it is due, a failure does not stop the app.
- [x] Review fixes (2026-12-24), each with a test:
  - Disabling a user, changing their role or doctor, or resetting their password ends their open sessions and live boards. Before, an open login kept working (ADR 0007).
  - A Kafka outage with 100 or more waiting events no longer stops the other scheduled jobs, and events of a queue day cannot reach Kafka out of order with two instances (ADR 0023, V11).
  - A double click, a held N key or a retry calls one patient, not two (ADR 0024).
  - A day nobody closed is closed at 3 a.m. clinic time (ADR 0025).
  - Rate limits fit many patients behind one address (ADR 0014); the errors on the Hindi pages are in Hindi; `processed_event` is cleaned up; decisions 0002 and 0006 are written down; MIT license.
- [x] Telegram alerts (2026-12-24, ADR 0022; polling instead of the planned webhook): button on the token page, `TelegramBot` (long polling, one poller through a Redis lease), `TelegramLinks`, `TelegramChannel`, sending on its own thread. Tests against `FakeTelegram`: `TelegramApiTest` (6), `TelegramIT` (8). Tried with a real bot and chat on 2026-12-24: the link, the near-turn and the called alert were all accepted by Telegram on the first attempt, 4 seconds after they were planned, and both alerts arrived on the phone.
- [x] Setup by the front desk and doctor profiles (2026-12-25, ADR 0027, V12): receptionists manage doctors and queues; speciality, problems treated, fee and days off per doctor; public clinic page `/c/{clinic}`; queues can be switched off; a lost TV link can be replaced; clinic address and phone; printed slip for walk-ins; the doctor and queue lists fit a phone.

## Next
1. Phase 9 — public deploy: needs a VM and a domain; then the live link in the README, tag `phase-9`.
2. Phase 10 — pilot.
3. Accuracy: estimates still lean short. Learning each doctor's usual late start is the next candidate (ADR 0020), once there is real data.

## Open questions
None. Earlier ones are answered in ADR 0009.

## Notes / decisions
- `Ids.newId()` uses random UUIDs, not UUIDv7: UUIDv7 needs the current time and the only allowed time source is an injected `Clock`.
- Upgraded to Boot 4.2.1 and Modulith 2.2.0 on 2026-12-24. `server.forward-headers-strategy` became `server.request.header.forwarded.strategy`, and `server.error.*` in the prod profile (ignored since Boot 4.0) became `spring.web.error.*`.
- Phase 1 choices not spelled out in PLAN (kept small, easy to change):
  - A DOCTOR login must be linked to a doctor record; other roles must not be.
  - Creating a clinic also creates its first CLINIC_ADMIN (otherwise nobody could manage it).
  - Doctors and receptionists may read the doctor and queue lists; only CLINIC_ADMIN changes them or sees staff.
  - A SINGLE queue has at most one doctor (zero allowed during setup). Queue slugs can't change after creation (printed on QR posters).
  - Granting PLATFORM_ADMIN from a clinic is a 403. Passwords 8–72 chars (BCrypt limit). Usernames lowercase.
  - Login failures all show one generic message so usernames can't be probed.
  - `settings` jsonb columns are not mapped yet (DB default `{}`).
  - Dev seed: token prefixes A (`dr-sharma`) and B (`general`); one fixed dev TV display key in `application-dev.yml`.
- Phase 2 state machine choices (PLAN §4 leaves these open):
  - WAITING → IN_CONSULTATION ("walked straight in") is allowed and flagged `DIRECT_START`.
  - A forced no-show is flagged `FORCED_NO_SHOW` only when it happens before the grace period ends; the grace boundary itself counts as elapsed.
  - The SYSTEM actor can't cancel; day close uses its own command (open tokens → EXPIRED, IN_CONSULTATION → COMPLETED + `AUTO_CLOSED`).
  - Refusals carry a reason: illegal transition, grace not elapsed, or recall on another day.
- Phase 2 policy choices (PLAN §5 leaves these open):
  - Calling an EMERGENCY leaves the PRIORITY-in-a-row counter unchanged.
  - PRIORITY served because no NORMAL is waiting still counts up (as in the §5 pseudocode), so the next NORMAL to arrive goes first.
  - Recall with fewer waiting NORMALs than the offset: key = highest waiting key (any priority) + 1; if nobody waits, the token keeps its key.
  - Equal sort keys (two recalls behind the same token) are ordered by token number.
  - `maxConsecutivePriority` may be 0 (NORMAL always first); `recallInsertOffset` must be at least 1.
  - `NextTokenPolicy`, `TokenView`, `QueueSnapshot` are public in `queue` because the ETA module will reuse them.
- Phase 2 crypto choices (PLAN §9.4 leaves these open):
  - Accepted phone input: Indian numbers with or without +91 / 91 / 0091 / leading 0, spaces, dashes, dots, brackets; must be a mobile (10 digits, starting 6–9). Other countries need `+` or `00`. Error message never repeats the input (`invalid-phone`, 400).
  - Encrypted value layout: version byte (1) + 12-byte random IV + ciphertext + 16-byte GCM tag. The version byte is there for future key rotation.
  - `BAARI_PHONE_PEPPER` is base64, at least 32 bytes (PLAN didn't fix a format). Both keys are validated at startup; missing or bad keys stop the app and name the env var, never the value.
  - Dev keys in `application-dev.yml`, test keys in `AbstractIntegrationTest` (both public, labelled as such).
  - `common.crypto` is a Modulith named interface so `queue` can use it.
  - `PhoneNumber.toString()` is masked, so an accidental log line can't leak a number.
- Phase 2 queue day choices (PLAN §3, §7, §11.1 leave these open):
  - `token_event.token_id` is nullable (PLAN has NOT NULL) so day events (opened, paused, resumed, closed) take a seq too; the per-day sequence stays gap-free.
  - Added a `QueueDayResumed` event (not in the §11.1 list) so every day status change has one.
  - Repeating an action already in effect (open an open or paused day, pause a paused one, resume an open one, close a closed one) is a no-op that returns the day. A closed day can't be reopened, paused or resumed (410 `queue-closed`). Acting before today's day exists is 409 `queue-not-opened`.
  - Open uses `INSERT … ON CONFLICT DO NOTHING`, so concurrent opens create one day (tested with 20 threads).
  - Who may run a day: any staff of the queue's clinic; a DOCTOR only for assigned queues (else 404); platform admin 403.
  - Day close writes one `token_event` per changed token (EXPIRED, or COMPLETED for auto-closed consultations) and one `QueueDayClosed` outbox event with the counts; no per-token outbox events. Close events are recorded as STAFF with the closing user's id.
  - Outbox row id = event id; aggregate = queue day; partition key = queue day id; event type = record name. `flags` stores `TokenFlag` names (upper case).
  - New `clinic.QueueDirectory` gives the queue module a queue and its clinic's time zone (no permission check; the queue module checks access).
- Phase 2 token issuance choices (PLAN §6.1 / Appendix A leave these open):
  - Order inside the transaction: lock the queue day row, then check idempotency key → day status → active token for the phone → open-token limit, then take the number. Everything is checked under the lock, so the unlocked pre-check PLAN mentions isn't needed, and no number is ever burned (a failed request rolls its number back). The unique constraints stay as a backstop: on a violation the whole transaction is retried once so the checks see the winning row. That retry path isn't exercised by a test (it can't be reached while every issuer takes the lock).
  - A retry with the same idempotency key returns its token whatever happened since, even after the day closed (status EXPIRED, position null).
  - While a day is PAUSED, QR joins get 423 but reception can still add walk-ins.
  - Open-token limit (`max-open-tokens`, 300) counts WAITING, CALLED, IN_CONSULTATION and NO_SHOW (same set as the phone index); over the limit → 409 `queue-full`. Applies to walk-ins too.
  - Patients joining by QR are always NORMAL; reception picks the priority for walk-ins. Name required (≤ 60 chars) for both; phone optional; walk-in idempotency key optional.
  - `position` is 1-based (1 = called next), computed with `NextTokenPolicy.projectOrder`.
  - Display code `A-017`: prefix + number padded to 3 digits, longer above 999. Public code: 22 random base62 characters (`SecureRandom`).
  - 409 `already-in-queue` names only the other token's display code, never its public code.
  - `baari.queue.*` settings bound in `QueueProperties` with the PLAN §14 defaults.
- Phase 2 token action choices (PLAN §4, §6.2, §6.3 leave these open):
  - Every action locks the token's queue day, then loads the token (fresh, after the lock). The token's location is read first with a projection query so the entity isn't cached before the lock. Because actions on one day are serialized, a conflicting second action normally gets 409 `illegal-transition`; `@Version` conflicts map to 409 `concurrent-modification` as a safety net.
  - Who is calling (call-next and override call): a DOCTOR always calls for themselves (naming another doctor → 400); reception/admin must name the doctor on a POOL queue (400 otherwise); a SINGLE queue defaults to its doctor. The doctor must be assigned to the queue (400).
  - Call-next works while the day is PAUSED, not when CLOSED; nobody waiting → 409 `no-one-waiting`.
  - Override call (`CallSpecific`) doesn't change the PRIORITY-in-a-row counter.
  - Direct start (WAITING → IN_CONSULTATION) sets the doctor only when it's obvious: the caller's own doctor login, or a SINGLE queue's doctor; otherwise it stays empty.
  - No-show before grace without force → 409 `grace-not-elapsed`.
  - Recall clears `called_at` and the doctor, so the timestamps describe the call that led to the consultation. Recall on a later day → 409 `illegal-transition`.
  - Patient cancel uses the public code (unknown → 404); cancelling again → 409.
  - Setting the priority a waiting token already has is a no-op (no event).
  - Staff token view includes name and last 4 phone digits, never the full number or the public code.
  - Concurrency test 5: PLAN's "complete vs no-show" can't race (no status allows both), so the test races start vs forced no-show on a CALLED token, plus a double-clicked complete.
- Phase 2 REST API choices (Appendix A leaves these open):
  - REST controllers live in `com.baari.queue.api` (not `web`), so `WebErrorAdvice` (HTML error pages for `com.baari.web`) doesn't catch their errors and they get RFC 9457 JSON from `ProblemDetailAdvice`.
  - Security: `/api/public/**` open and CSRF-exempt (no session to forge); `/api/staff/**` needs CLINIC_ADMIN, DOCTOR or RECEPTIONIST (platform admin 403) plus CSRF. Not logged in: `/api/**` → 401, pages → redirect to `/login`.
  - Join and walk-in: 201 when created, 200 when the idempotency key was used before. The key may come in the body or the `Idempotency-Key` header (body wins); join without either → 400.
  - Join response: `{publicCode, displayCode, status, priority, position}` (an always-empty `eta` field was removed on 2026-12-24). `qrWindow`/`qrSig` accepted and ignored until Phase 8.
  - Public queue view (`GET /api/public/queues/{clinicSlug}/{queueSlug}`): queue id, clinic and queue names, active doctors' names, today's status (null = not opened), waiting count. Typical wait added in Phase 4.
  - Public token view: display code, status, position and people ahead (WAITING only), now-serving codes (called or in consultation, latest first), queue name and today's status. No name, phone or ids.
  - Patient cancel returns the token view; staff mutations return the staff token view; walk-in returns the issued token (with its public code, so reception can share the link); day actions return the day.
  - Board: today's day (null if not opened) and tokens split into waiting (in call order), called, in consultation, no-show, finished.
  - ADRs written: 0003 (counter row), 0004 (call-next row lock), 0005 (transactional outbox).

## Session log
- 2026-12-26 (Redis away) — With Redis stopped, every page tried and joining hung for more than 12 s. Now every wait for Redis ends after 1 s, patient pages ignore the staff cookie, and staff get a 503 "try again in a moment" (ADR 0031). `RedisOutageIT` pauses the real Redis; its 4 tests failed before the fix. On the running stack with Redis stopped: patient pages 0.07 to 1.9 s, staff message at once, login back 2 s after Redis returned, and live updates between the two instances worked again. Full suite green: 406 unit, 389 integration, 24 simulator tests. Next: the public deploy.
- 2026-12-25 (remaining risks) — Followed up what the security review had left open (ADR 0030). Strangers can no longer lock staff out of a computer they have used before: known browsers are counted apart. Joining with a phone number that already has a token no longer names the token. The packages in all container images were looked up: the app image installs pending updates, Kafka is 4.3.2, Caddy is built again with a patched Go. Tried on the running stack. Full suite green: 393 unit, 385 integration, 24 simulator tests. Still open: only a code by SMS could prove whose phone number it is. Next: interview preparation, then the public deploy.
- 2026-12-25 (security review) — Reviewed the code and attacked the running stack on this computer (ADR 0029). No way into another role, clinic or doctor's queue was found, and no secret in the Git history. Fixed, with tests where code changed: a gap in the rate limits, unlimited live streams and request sizes, login-page sessions kept for 12 hours, invisible characters in names, passwords over 72 bytes, four outdated libraries, development ports open to the network, rights of the build and the containers. Also: the dark mode switch moved into the top bar, and dark mode is neutral grey. Full suite green: 393 unit, 380 integration, 24 simulator tests. Accepted for now: the 15-minute lock can be triggered by a stranger, and a known phone number reveals its token number. Not checked: system packages inside the container images. Next: interview preparation, then the public deploy.
- 2026-12-25 (dark mode and slow phones) — Dark mode (follows the device, with a switch), small motion, files kept for a year under hashed addresses, a plain-request fallback for every live stream, a token page that works without scripts, time limits and "sending" signs (ADR 0028). On a simulated slow phone a second page shows its text after about 1.6 s instead of 2.3 s and downloads 2 KB instead of 11 to 15. Full suite green: 384 unit, 372 integration, 24 simulator tests. Checked in Chrome: every page in both themes (contrast, no overflow), blocked stream, no `EventSource`, lost connection, no scripts, old-browser styles. Not checked: a real old phone. Kept for later: booking a token for another day.
- 2026-12-25 (second review) — Tried to break the running app and fixed what came up, each with a test: a wrong address showed JSON to people instead of a page; a double click added a doctor twice (`forms.js` sends each form once) and simultaneous "Add queue" requests gave a 500; a queue without a doctor could be opened though nobody could be called; a queue switched off during the day still took online joins; every new queue was offered the letter A. Error pages are now in Hindi too. The README shows the REST API with an example, and the API list in PLAN no longer names admin endpoints that were never built. Full suite green: 384 unit, 365 integration, 24 simulator tests. Every role's pages checked in the browser at desktop and phone width.
- 2026-12-25 (doctors and setup) — Built what the first feedback asked for: reception can add doctors and queues, and patients see who treats what and when (ADR 0027). Full suite green: 382 unit, 360 integration, 24 simulator tests. Clicked through as reception in the browser: edit doctors, add a queue, add a walk-in, open the slip; pages checked on desktop and phone width, the clinic page also in Hindi. Not checked: a slip on a real receipt printer. Left out on purpose: appointments, clinic-wide holidays. Next: the public deploy.
- 2026-12-25 (new look) — Every page restyled; staff start on today's queues; the console says the next step, uses everyday words and keeps rare actions behind "⋯"; the TV number is larger; the token page explains Telegram's one tap and shows a QR code on computers (ADR 0026). `/staff/queues` now shows the start page. Full suite green: 359 unit, 339 integration, 24 simulator tests. Clicked through a pool queue's day in the browser (open, add, priority, call, start, finish, no-show, recall, cancel). Not checked: a real Telegram alert through the shared link. Next: the public deploy.
- 2026-12-24 (shared copy) — `ops/share`: a second copy of the demo for feedback over ngrok, with random passwords and its own database (ADR 0015, decision 8). Checked without the tunnel: public passwords and the public TV key are refused, faked addresses don't get around the login limit, it can't be reached over Wi-Fi, and `fresh` leaves the normal demo alone. Tried through a real ngrok link on 2026-12-25: joining, live updates, https QR links and the login limit all work. While it runs it uses the Telegram bot instead of the normal demo (one bot, one running stack).
- 2026-12-24 (review) — Reviewed the whole project and fixed what came up; see "Review fixes" above. Full suite green: 347 unit, 337 integration, 24 simulator tests (one integration test needs a start time later the same day and was skipped, as the run was after 10 p.m.; it passed on 2026-12-25). Checked in the browser on the production stack: a double click and a held N key call one patient, and yesterday's forgotten days were closed at startup. Next: the public deploy.
- 2026-12-24 — Spring Boot 4.2.1 and Modulith 2.2.0; two renamed settings corrected. `EtaIT` waits for the notification planner before it changes a setting (it could keep the old value on a slow machine). Full suite green: 317 unit, 295 integration, 24 simulator tests. Next: Telegram bot and the doctor timetable decision, then the README visuals.
- 2026-12-23 (skipped items) — Built what earlier phases had left out: the analytics page and API (ADR 0018), the wait to expect on the join page, its API and the TV, alerts in the language the patient joined in (V8), and settings per clinic (ADR 0019). Fixed: the accuracy page lost no-shows once the day closed; `baari.queue.default-service-minutes` was never read and is gone. Updated Kafka, Caddy, Prometheus, Grafana, the GitHub actions, Maven, two libraries and two build plugins. Not taken: Spring Boot 4.2.1 with Modulith 2.2.0 (needs a decision), Java 25 and PostgreSQL 18 (their CI fails). Next: that decision, the Telegram bot, doctor timetables, README visuals, the public deploy.
- 2026-12-23 (docs) — The command list now lives in `docs/COMMANDS.md`, linked from the README. No code changes. Next: the public deploy.
- 2026-12-23 (Wi-Fi demo) — `ops/lan.env` lets phones on the same Wi-Fi join the local production stack (README). Fixed: the demo driver crashed on every tick when today's day was not open yet (`"day": null`), so a fresh stack never moved; regression test added. Fixed: the big token code wrapped over two lines on the "It is your turn" screen and the TV. Checked in the browser: join on the Wi-Fi address, live estimate, staff call, TV, poster QR link. Checked on a real phone over Wi-Fi: join, token page, green "It is your turn" screen after a staff call. 309 unit, 267 integration, 24 simulator tests green. Next: the public deploy.
- 2026-12-23 — Status check, no code changes. Full `./mvnw verify` green: 309 unit, 267 integration, 23 simulator tests, coverage rule met. Next is unchanged.
- 2026-11-20 (Phase 5, in progress) — Outbox relay, dedup, DLT, notification planner and dispatcher, actuals consumer, ADR 0011, `OutboxRelayIT` (4) and `NotificationIT` (6). Telegram waits for a bot. Next: full verify, then Telegram.
- 2026-11-20 (Phase 4) — ETA v1 in one go: queue read models, pure estimators, projector, smoother and display rounding (61 unit tests), `EtaService`, prediction log with actuals and metrics, V4 migration, token page, stream and console wiring in English and Hindi, ADR 0010, `EtaIT` (17). Next: browser check, push, CI, tag `phase-4`, then Phase 5.
- 2026-11-20 (Phase 3 close) — CI green on `1a1e5b8`, reconnect check done by hand, open questions decided (ADR 0009), tagged `phase-3` on `1a1e5b8`. Next: Phase 4.
<!-- newest first: YYYY-MM-DD — what was done, what's next -->
- 2026-11-22 — QR codes on the poster and the rotating TV (ZXing core, ADR 0017); change-your-own-password page for every role with other sessions ended (ADR 0016 updated). Next: public deploy, once there is a VM and a domain.
- 2026-11-14 (Phase 3) — All Phase 3 tasks in one go: SSE hub with Redis fan-out and coalescing, patient join/token pages, staff console, TV display, poster print view, English and Hindi, ADR 0008, 33 new tests. Pushed. Next: reconnect manual check, CI, tag `phase-3`, then Phase 4.
- 2026-11-14 (Phase 2) — Task 7: public and staff REST APIs, `QueueQueryService` (join page, token page, board), API security rules, journeys J1–J7 and an API security/error matrix (20 integration tests), ADRs 0003–0005. Next: full verify with unit tests, push, CI, tag `phase-2`.
- 2026-11-14 (Phase 2) — Task 6: `TokenActionService` (call-next with day lock, override call, start, complete, no-show, recall, staff and patient cancel, priority), token events, 409 mapping for version conflicts, 34 integration tests incl. concurrency tests 4 and 5 ×5. Next: REST APIs + journeys + ADRs.
- 2026-11-14 (Phase 2) — Task 5: `TokenService` join and walk-in (lock → checks → number), `QueueProperties`, display/public codes, `TokenJoined` event, 34 integration tests incl. concurrency tests 1, 2, 3, 6 ×5. Next: staff transitions.
- 2026-11-14 (Phase 2) — Task 4: V3 migration, `QueueDayService` (open/pause/resume/close), `EventLog` (token_event + outbox), Token/QueueDay entities, 17 integration tests. Next: `TokenService` join / walk-in.
- 2026-11-14 (Phase 2) — Task 3: `common.crypto` (PhoneNumber, Masking, FieldCipher AES-256-GCM, PhoneHasher HMAC-SHA256, EncryptedStringConverter, startup key checks), 48 unit tests. Next: V3 migration + `QueueDayService`.
- 2026-11-14 (Phase 2) — Task 2: `NextTokenPolicy` (next, projectOrder, recallSortKey), 22 unit tests incl. 1,000 random queues; added to the 100% branch rule. Next: `common.crypto`.
- 2026-11-14 (Phase 2) — Task 1: `TokenStateMachine` (pure), 104 unit tests, JaCoCo check enforces 100% branch coverage (48/48). Next: `NextTokenPolicy`.
- 2026-11-14 (end) — Phase 1 pushed, CI green, tagged `phase-1`. Next: Phase 2.
- 2026-11-14 (later) — Phase 1 built in 5 commits (schema, admin services, security, dev seed, admin pages); all Done-when items covered by tests. Next: push + CI + tag, then Phase 2.
- 2026-11-14 — Pushed to github.com/Rishi5200/Baari; CI green. Phase 0 done, tagged `phase-0`. Next: Phase 1.
- 2026-11-10 (later) — Docker fixed. Full verify with ITs green, dev profile healthy, Failsafe and line-ending bugs fixed. Next: remote + CI, then Phase 1.
- 2026-11-10 — Phase 0 built without Docker: POMs, wrapper, skeleton, test infra, ops files, CI, ADR 0001. Integration tests unrun.
