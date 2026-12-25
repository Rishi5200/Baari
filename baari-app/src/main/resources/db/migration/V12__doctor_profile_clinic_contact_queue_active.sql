-- What patients read about a doctor (speciality, problems seen, fee ...), as JSON like the hours:
-- always read whole with the doctor (ADR 0027).
ALTER TABLE doctor ADD COLUMN profile jsonb NOT NULL DEFAULT '{}'::jsonb;

-- The doctor's current or next days off, both included, in the clinic's time zone.
ALTER TABLE doctor ADD COLUMN off_from date;
ALTER TABLE doctor ADD COLUMN off_until date;
ALTER TABLE doctor ADD CONSTRAINT doctor_days_off
  CHECK ((off_from IS NULL) = (off_until IS NULL) AND off_from <= off_until);

-- Shown on the clinic's public page.
ALTER TABLE clinic ADD COLUMN address text;
ALTER TABLE clinic ADD COLUMN phone text;

-- Queues are switched off rather than deleted: past days refer to them.
ALTER TABLE service_queue ADD COLUMN active boolean NOT NULL DEFAULT true;
