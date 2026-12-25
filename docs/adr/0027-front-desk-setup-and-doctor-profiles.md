# 0027. The front desk keeps doctors and queues up to date, and patients see who treats what

Date: 2026-12-25 · Status: Accepted

## Context
Only the clinic admin could add a doctor or a queue. In a small clinic the owner is often a doctor in the
middle of consultations, and the receptionist is the one who knows that Dr. Gill is away on Friday.
Patients, in turn, saw a queue name and a doctor's name, but not which problems that doctor treats or when
they are in. A scanned code led straight into one queue, right or wrong.

## Decision
1. **Receptionists manage doctors and queues**, like the clinic admin. Staff logins, clinic settings and
   reports stay with the admin, because a login or a limit can lock others out. Doctors still can't
   change either. The URL rules and `Permissions.requireFrontDesk` in the services both enforce it.
2. **A doctor has a profile**: speciality, qualifications, up to 12 problems in everyday words, a short
   text and the fee. Everything but the name is optional. It is stored as JSON (`doctor.profile`), like
   the weekly hours: it is only ever read and written as a whole.
3. **Days off are one range of dates** beside the weekly hours. On such a day the wait estimate treats the
   doctor as away, unless they called or started a patient in the last 30 minutes.
4. **The clinic has a public page**, `/c/{clinicSlug}`: every active doctor with today's hours (or the next
   day they are in), the problems they treat and the queues they serve with the current wait. The rest is
   folded away. The join page shows the same doctors in short and links to it.
5. **A rotating-code queue is listed without a link.** Its point is that nobody joins from home, so the
   page says to scan the code on the clinic's screen.
6. **Queues can be switched off** instead of deleted, as tokens and statistics refer to them. A day that is
   already open can still be finished, but nobody new joins online.
7. **The TV key can be replaced.** Only its hash is stored, so a lost key could not be shown again and the
   queue had to be made anew. The old key stops working at once.
8. **Walk-ins get a slip**: after "Give a token" the console names the number and offers a printable slip
   with a QR code to the patient's own page. It has no name on it, as slips get lost.

9. **A queue without an active doctor can't be opened.** Reception can now set up a queue in any order, and
   patients would otherwise join a line that nobody can call.

## Consequences
- Good: a new doctor can be set up at the desk, and patients can choose the right queue themselves.
- Good: the timetable that already drives the estimates is now visible to patients.
- Bad: only one range of days off at a time, and none for the clinic as a whole. A public holiday has to be
  entered for each doctor.
- Bad: what staff type is shown in the language they typed it in.
- Bad: replays for model training ignore days off, as they do past changes of the hours (ADR 0020).
- Bad: a receptionist can change what patients read about a doctor. Changes are not logged per person yet.

## Tests
`PermissionsTest`, `ClinicAdminServicesIT` and `AdminPagesIT` (who may do what, other clinics get 404),
`DoctorViewTest`, `DoctorCardsTest`, `DoctorPresenceTest` (hours and days off), `ClinicPageIT` (the public
page, the slip, no session, no patient names), `QueueDayServiceIT` (a queue that is switched off, or has no doctor).

## Alternatives considered
- A separate permission per person: more to set up than a clinic with one receptionist needs.
- Suggesting a doctor from typed symptoms: that is medical advice, and wrong answers do harm. The clinic
  writes the list of problems itself.
- Appointments: a different product with its own rules. Baari is about today's queue.
