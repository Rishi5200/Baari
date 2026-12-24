# 0024. "Call next" carries an idempotency key

Date: 2026-12-24 · Status: Accepted · Extends ADR 0004

## Context
The day lock (ADR 0004) makes sure two doctors never get the same patient. It does nothing about one
person sending the same request twice, because the second one is a valid call for the next patient.
Three things did that: a double click, a held-down N key (the browser repeats it), and a second
press when a slow network gave no answer. Each time a patient was called whom nobody expected.

Calling several patients in a row is also normal: some doctors keep the next one ready at the door.

## Decision
- `POST …/call-next` takes an optional `Idempotency-Key` header, as joining already does. The key is
  stored on the token it called (`token.call_key`, unique per queue day). The same key again returns the
  same patient and changes nothing. It is looked up under the day lock, so two copies of one request
  arriving together also call one patient.
- The console makes one key per press and uses it for up to three tries when there is no answer.
- The console ignores repeated keydown events, and rests the button until the answer is in and
  another 1.5 seconds have passed.

## Consequences
- Good: a retry is always safe, and the patient list and the TV never jump by two.
- Good: calling ahead on purpose still works; it takes a second press after the pause.
- Bad: a client that sends no key has no protection. The demo driver is one; it never retries.

## Tests
`TokenActionServiceIT`: the same key returns the same patient, also after the consultation began, and
when two copies race. `JourneysIT`: the same through the HTTP header.

## Alternatives considered
- Refuse to call while a patient is still in the CALLED state: breaks calling ahead, and a pool of
  doctors has several called patients at any time.
- Only disable the button: does not help when the answer is lost on the way back.
- Refuse a second call within a few seconds on the server: guesses, and gives an error to a doctor who
  meant it.
