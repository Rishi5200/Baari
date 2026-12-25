# 0020. Doctors' weekly hours, and waits counted from the start time

Date: 2026-12-24 · Status: Accepted

## Context
The app assumed that a free doctor can start the next patient now. A patient who joined at 09:00 for a
doctor who comes at 09:30 was told "a few minutes". ADR 0012 named this as a reason estimates lean
short at JOIN, and left the timetable as a product decision. Decided: patients may join before
the doctor arrives, and their wait is counted from the doctor's start time.

## Decision
- **Hours belong to the doctor**: up to two sessions per weekday, in the clinic's time zone, edited on
  the doctor form (`WorkingHours`, stored as JSON in `doctor.hours`, V9). They are always read whole
  with the doctor, so a table of their own would only add a join. No hours means the old behaviour.
- **Hours only inform the estimate.** They never open or close a day, refuse a join or stop a call.
  Reception still opens the day; patients can join from that moment.
- **Is the doctor here?** (`DoctorPresence`, pure). Someone in the room, or a call or consultation
  start in the last 30 minutes, means yes, whatever the timetable says: doctors start early and run
  over. Otherwise the timetable decides: inside a session they are here, before one they come at its
  start, and after the last one (or on a day without hours) they are away.
- **`QueueProjector`** makes a coming doctor free at the start time. An away doctor takes no patients,
  unless every doctor of the queue is away: the day is open, so somebody must be working.
- **A doctor who is late counts as here** once the start time has passed. Nothing learns how late a
  doctor usually is (PLAN §8.3 `doctorLateStartS`).
- **What patients see**: "The doctor starts at 9:30 am" on the join page (also before the day is
  opened), the token page and the TV, while no doctor of the queue is here.
- **"Come back" alerts wait.** They used to go out as soon as a patient was near the front, which for
  an early joiner is hours too soon, and each is sent only once. They are now due 20 minutes before the
  start, or at once if the doctor begins early.
- **Quiet queues are refreshed once a minute.** Live pages were only updated by changes, and before the
  doctor arrives nothing changes, so the wait would have stood still.
- Smoothing (`EtaSmoother`) gives way when the shown range ends before the doctor can be there.

## Consequences
- Backtest (`docs/eta-evaluation.md`, 14 simulated days, Rolling): for patients who join before the
  start time the mean error falls from 27.9 to 17.6 min. They are only 70 of 1,550 joins, so the error
  over all joins falls from 10.0 to 9.5 min and the overall error from 7.4 to 7.3. Early joins were not
  the main reason for the short bias: joins during a session still lean 4.1 min short.
- What is left for early joiners (17.5 min short) is mostly late doctors: in those 14 days they started
  14 min after the hour on average. Learning that per doctor is the next step if real data shows it too.
- Replays for model training use today's hours for past days, as they do for settings (ADR 0019).
- For up to 30 minutes after the last morning patient, a new patient is still told a short wait.
- A queue so long that it runs past the end of a session is projected as if the doctor stays.
- Holidays and one-off changes are not modelled; the admin edits the hours, or reception does not open
  the day. (Days off per doctor were added later, ADR 0027.)
