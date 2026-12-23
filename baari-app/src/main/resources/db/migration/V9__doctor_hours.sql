-- A doctor's weekly sessions (ADR 0020), in the clinic's time zone. Empty: no timetable, so waits
-- assume the doctor is there whenever the queue is open.
ALTER TABLE doctor ADD COLUMN hours jsonb NOT NULL DEFAULT '{"sessions":[]}'::jsonb;
