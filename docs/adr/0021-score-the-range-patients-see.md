# 0021. Score the range patients see, and catch up on missed calibration

Date: 2026-12-24 · Status: Accepted

## Context
The demo's analytics page said 42% of patients started within the range estimated when they joined,
against a goal of 60 to 70%. Two causes were in how we measure, not in the estimate:

- The score used the projector's exact range (on average 2.7 minutes wide in the demo). Patients never
  see it: `EtaDisplay` rounds it to "5–10 minutes" or "a few minutes". Someone told "a few minutes" and
  seen after 30 seconds could count as a miss. Judged by what they read, it was 63%.
- The nightly calibration (ADR 0012) runs at 02:45 UTC. The demo was never running at that time, so it
  had never run, and a missed run was never made up.

## Decision
- **The score is about the shown range.** `EtaDisplay.holds` decides, ends included; "a few minutes"
  means up to 5 minutes, "more than 2 hours" means 2 hours or more. The result is stored with the actual
  wait in `eta_prediction.in_shown_range` (V10, which also scores the existing rows), so the rounding
  rule lives in Java only. Analytics, the accuracy page, the calibration, the metric
  `baari.eta.in_range`, the training report and the backtest all use it.
- The exact range stays logged, so the old score can still be computed.
- **Calibration also runs when the app starts.** The rule of one step per clinic per day already makes
  extra runs harmless. A failure there is logged and never stops the app from starting.

## Consequences
- Coverage figures from before this change are not comparable with later ones.
- The estimate did not get better by this; the mean error is the same.
- In the backtest the calibrated range now holds the wait of 67% of all predictions and 65% of those
  made on joining. The factor settles at 1.9 (1.2 when it aimed at the exact range), so patients see
  wider ranges than before.
- Widening the exact range by a small step may not change the rounded one, so calibration can take a
  few more nights to show an effect.
- For the later predictions (10, 5, 3 and 1 places to go) the screen may still hold a slightly older
  range because of smoothing (`EtaSmoother`); the score uses the new range, rounded.
