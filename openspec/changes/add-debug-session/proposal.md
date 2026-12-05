# Proposal

## Why

An investigation needs the payload, headers and stack trace of one case. Today they come only on an operation written at `DEBUG`, for every request, and an application with automatic events never has them (SW-333). The pattern is the debug session of Datadog and Sentry: one case, for a limited time.

The contract (`tenavu/tenavu-contract`) owns the behaviour of the family and changes first.

## What Changes

- Four application properties choose what to debug and until when:

```properties
tenavu.debug.client_ids=8f2c41d07a9e4b6c
tenavu.debug.business_keys=ORDER-8841
tenavu.debug.correlation_ids=
tenavu.debug.until=2026-12-06T18:00:00Z
```

- For an execution that matches one value, each event gets one extra line at severity `DEBUG` with what `DEBUG` adds: headers listed in `tenavu.log.headers`, `url.query`, stack trace, and the payload when `tenavu.payload.enabled=true`. Manual, scope and automatic events alike, also those below the log level.
- The original line does not change. The extra line has `tenavu.debug_session: true` and goes to the category `tenavu.logger.debug` at log4j level `INFO`, so it shows with the default configuration and can be routed or silenced.
- The expiry is required, at most 24 hours ahead; at most 10 values; a fixed cap of 10,000 extra lines for each deployment.
- Data policy and floor are unchanged: payload and stack trace are only on a line of severity `DEBUG`, masked.

## Capabilities

### New Capabilities

- `debug-session`

### Modified Capabilities

- None: events of other executions, and the original events of a matched one, are unchanged.

## Impact

`Settings`, `TracePointFields` inputs, `LogOperations`, `OutboundCall`, automatic events, the state kept for an execution. Tests, README, `docs/architecture.md`, `docs/performance.md`, the contract pin. No new dependency.

## Out of scope

- Turning it on without a restart, or from outside the application's properties.
- Past requests: a property change restarts the application on CloudHub.
- Matching on any other header or field; `TRACE` extras.
- Passing the session to the next application: each one has its own properties (the business key and the correlation id travel, so the same values work there).

## Implicit requirements

- Errors and invalid input: values without `until`, an `until` that is not a UTC or offset instant or is more than 24 hours ahead, or more than 10 values stop the deployment. An `until` already past turns the session off with one warning, so a later restart never fails.
- Limits: 24 hours, 10 values, 10,000 lines, matched executions held in bounded memory.
- Repetition and idempotency: a line already written at `DEBUG` or `TRACE` and enabled gets no extra line, and neither does one with nothing to add.
- Concurrency: only the matched executions carry the mark; the line count is shared.
- Security: only who can change the application's properties turns it on; the values are never written to a warning; masking applies as for any `DEBUG` event.
- Logs and observability: one warning at deployment says a session is on, with how many values and until when; one warning when the line cap is reached.

## Decided with the owner (2026-12-05)

One extra `DEBUG` line and the original unchanged; own category visible with the default configuration; expiry required, 24 hours and 10 values; payload only with `tenavu.payload.enabled=true`.

## Open questions for G1

1. A cap of 10,000 extra lines for each deployment, then the session stops with one warning. Why: a busy `client_id` for 24 hours would otherwise write payloads without end. Recommended: yes, fixed.
2. The extra line is marked `tenavu.debug_session: true`. Why: it repeats a trace point, and a query that counts `server.end` must be able to leave it out. Recommended: yes.
3. What matched only later is not written again: a business key given at a later step, or a `client_id` seen at `server.start`, apply from that event on. `client_id` needs a `server.start` (written or automatic). Recommended: accept.

## Documentation

`README.md`, `docs/architecture.md`, `docs/performance.md`. After merge: vault `10-personal/projects/mulesoft/tenavu/_index.md` and `reference/contrato.md`.
