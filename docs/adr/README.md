# Architecture decisions

Why Baari is built the way it is, one decision per file. A changed decision gets a new record.

| | Decision |
|---|---|
| [0001](0001-record-architecture-decisions.md) | Record architecture decisions |
| [0002](0002-modular-monolith.md) | One deployable application, split into checked modules |
| [0003](0003-queue-day-counter-row.md) | Per-queue-day counter row over a database sequence |
| [0004](0004-serialize-call-next.md) | Serialize call-next with a row lock (not SKIP LOCKED) |
| [0005](0005-transactional-outbox.md) | Transactional outbox for Kafka |
| [0006](0006-server-rendered-pages.md) | Server-rendered pages and plain JavaScript, no single-page app |
| [0007](0007-sessions-over-jwt.md) | Sessions over JWT for staff |
| [0008](0008-sse-live-updates-redis-fanout.md) | Live updates: Server-Sent Events, Redis pub/sub fan-out, full snapshots |
| [0009](0009-open-questions-resolved-after-phase-3.md) | Open questions resolved at the end of Phase 3 |
| [0010](0010-eta-v1-rolling-stats-projection-and-prediction-log.md) | ETA v1: rolling statistics, list-scheduling projection, smoothing and the prediction log |
| [0011](0011-outbox-relay-kafka-consumers-and-notifications.md) | Outbox relay, Kafka consumers with dedup, and notifications |
| [0012](0012-simulator-backtest-and-range-calibration.md) | Simulator, backtest and range calibration |
| [0013](0013-ml-consultation-length-model.md) | ML consultation-length model |
| [0014](0014-hardening-limits-headers-actuator.md) | Hardening: rate limits, anti-bot checks, headers, actuator port, last-admin guard |
| [0015](0015-production-stack-and-demo-driver.md) | Production stack, backups and the demo activity driver |
| [0016](0016-platform-admin-bootstrap.md) | The first platform admin on a real server |
| [0017](0017-qr-codes-as-svg-with-zxing-core.md) | QR codes drawn as SVG from ZXing core |
| [0018](0018-analytics-computed-on-request.md) | Analytics computed on request, not kept in aggregate tables |
| [0019](0019-settings-per-clinic.md) | Settings per clinic, as overrides of the platform's values |
| [0020](0020-doctor-hours.md) | Doctors' weekly hours, and waits counted from the start time |
| [0021](0021-score-the-range-patients-see.md) | Score the range patients see, and catch up on missed calibration |
| [0022](0022-telegram-by-long-polling.md) | Telegram alerts by long polling |
| [0023](0023-outbox-order.md) | One relay at a time, in the order events were written |
| [0024](0024-call-next-idempotency-key.md) | "Call next" carries an idempotency key |
| [0025](0025-close-forgotten-days.md) | A day nobody closed is closed by the system |
| [0026](0026-plain-staff-pages.md) | Staff pages say what to do next, and start with today's queues |
| [0027](0027-front-desk-setup-and-doctor-profiles.md) | The front desk keeps doctors and queues up to date, and patients see who treats what |
| [0028](0028-dark-mode-and-slow-phones.md) | Dark mode, small motion, and pages for slow phones and networks |
| [0029](0029-security-review.md) | What the security review changed |
| [0030](0030-locks-phone-numbers-and-images.md) | Strangers can't lock staff out, a phone number says less, images are patched |
| [0031](0031-when-redis-is-away.md) | When Redis is away, patients notice nothing and staff are told quickly |
