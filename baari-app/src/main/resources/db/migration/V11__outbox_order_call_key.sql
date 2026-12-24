-- The order events were written in (ADR 0023). created_at is read before the queue day is locked, so
-- two changes to one day can carry times that disagree with their real order. This number is given
-- out at insert, while the day is locked, so within a day it always follows the event sequence.
ALTER TABLE outbox_event ADD COLUMN insert_order bigint GENERATED ALWAYS AS IDENTITY;
CREATE INDEX outbox_unpublished_order ON outbox_event (insert_order) WHERE published_at IS NULL;

-- The Idempotency-Key of the call-next request that called this token (ADR 0024).
ALTER TABLE token ADD COLUMN call_key uuid;
CREATE UNIQUE INDEX token_call_key ON token (queue_day_id, call_key) WHERE call_key IS NOT NULL;

-- For the job that closes days nobody closed (ADR 0025).
CREATE INDEX queue_day_not_closed ON queue_day (service_date) WHERE status <> 'CLOSED';
