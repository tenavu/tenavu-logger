## Why

An application that handles errors with `tenavu-errors` gets an automatic `server.end` of a failed
flow with no `http.response.status_code`, so its outcome is `failure` and its category `technical`
also for a 400, 404, 409 or 422: a client's mistake reads as a system failure. The handler leaves
the answered status in `vars.tenavuErrorStatus`; the logger reads only `vars.httpStatus`, as
contract section 1 "Automatic events" states. Found in the CloudHub run of the family's example
(SW-328): 34 of 34 failed ends.

## What Changes

- `tenavu-contract` first: when an error left the flow, a usable `vars.tenavuErrorStatus` is the
  status of the automatic end, over `vars.httpStatus`.
- The automatic end reads it, and the pinned contract commit moves to that change.
- Outcome and category follow from the status by the rules that exist: no requirement of
  `business-trail` changes.

## Out of scope

- Hand-written `server.end` events (`log`, `log-json`), whose status stays the `status` parameter.
- Any change to `tenavu-errors`, and any other variable or a property that names one.
- An error handled by the application's own `on-error-propagate` that sets neither variable.

## Implicit requirements

- Errors and invalid input: a value that is not a whole number from 100 to 599 is ignored and
  `vars.httpStatus` decides, as today.
- Limits: n/a, one variable read.
- Repetition and idempotency: n/a, one end per execution already.
- Concurrency: n/a, the variables are the event's own.
- Security: only a whole number is written; no other part of the variable reaches the line.
- Logs and observability: this is the change.

## Documentation

`README.md` (automatic events); `docs/limits.md` if the CE test finds a case the runtime does not
give the variable; no vault note.
