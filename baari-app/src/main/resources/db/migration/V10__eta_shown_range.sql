-- Whether the real wait fell inside the range as patients read it (ADR 0021). range_min_s and
-- range_max_s are the exact range; on screen it is rounded ("5-10 minutes", "a few minutes").
-- Null until the actual wait is known.
ALTER TABLE eta_prediction ADD COLUMN in_shown_range boolean;

-- Predictions scored before this migration, with the rounding of EtaDisplay.
WITH mid AS (
  SELECT id, actual_wait_s AS actual, range_min_s / 60.0 AS lo, range_max_s / 60.0 AS hi,
         (range_min_s + range_max_s) / 120.0 AS mid,
         CASE WHEN (range_min_s + range_max_s) / 120.0 < 30 THEN 5 ELSE 10 END AS step
    FROM eta_prediction
   WHERE actual_wait_s IS NOT NULL
), shown AS (
  SELECT id, actual, mid, step,
         greatest(step, floor(lo / step + 0.5) * step) AS from_min,
         floor(hi / step + 0.5) * step AS to_min
    FROM mid
)
UPDATE eta_prediction p
   SET in_shown_range = CASE
         WHEN s.mid < 5 THEN s.actual <= 300
         WHEN s.mid > 120 THEN s.actual >= 7200
         ELSE s.actual BETWEEN s.from_min * 60
                           AND (CASE WHEN s.to_min <= s.from_min THEN s.from_min + s.step ELSE s.to_min END) * 60
       END
  FROM shown s
 WHERE s.id = p.id;
