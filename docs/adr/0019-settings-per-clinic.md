# 0019. Settings per clinic, as overrides of the platform's values

Date: 2026-12-23 · Status: Accepted

## Context
PLAN §3 and §14 let a clinic change values such as the no-show grace period; until now they were the
same for everyone, set in `application.yml`. The `clinic.settings` and `service_queue.settings` JSON
columns existed but nothing read them.

## Decision
- `clinic.settings` stores only what the clinic chose (`ClinicSettings`, all fields nullable). An
  absent field means "the platform's value", so later changes to a default reach every clinic that
  did not decide otherwise.
- The clinic admin edits them at `/admin/settings`. An empty field goes back to the standard value.
- Seven settings: usual consultation length, no-show grace, recall offset, priority patients in a
  row, open tokens per day, QR joins per phone, and how early patients are told to come back.
- Every value has a limit (for example at most 1,000 open tokens), so a clinic can tune the abuse
  protections but not switch them off.
- `QueueInfo` carries the settings, and `QueueProperties.forClinic` merges them. Calling, positions
  and estimates all get their policy settings that way, so the shown order stays the real order.
- Kept for the whole platform: how long names and phone numbers are stored (a privacy promise, not a
  preference). `service_queue.settings` stays unused until a clinic needs two queues to differ.
- `baari.queue.default-service-minutes` was never read; the estimator uses
  `baari.eta.default-service-minutes`. The dead setting is gone.

## Consequences
- No new query on the hot paths: the clinic row was already loaded for its time zone.
- A change applies to the next action. Estimates can take up to a minute, because the estimator is
  cached for that long.
- Nothing records who changed a setting or when. Replaying past days for model training uses today's
  settings, so a recent change makes that replay slightly less exact.
