# Proposal

## Why

An investigation needs the payload, headers and stack trace of one case. Today they come only on an operation written at `DEBUG`, for every request, and an application with automatic events never has the request headers (SW-333). The pattern is the debug session of Datadog and Sentry: one case, for a limited time.

The contract (`tenavu/tenavu-contract`) owns the behaviour of the family and changes first.

## What Changes

- Four application properties choose what to debug and until when:

```properties
tenavu.debug.client_ids=8f2c41d07a9e4b6c
tenavu.debug.business_keys=ORDER-8841
tenavu.debug.correlation_ids=
tenavu.debug.until=2026-12-06T18:00:00Z
```

- For an execution that matches one value, each event gets one extra line, severity `DEBUG`, with what `DEBUG` adds at that trace point (headers listed in `tenavu.log.headers`, `url.query`, stack trace, the payload when `tenavu.payload.enabled=true`). Manual, scope and automatic events alike, also those below the log level.
- The original line does not change. The extra line has `tenavu.debug_session: true`, no `tenavu.summary`, and takes, records and releases nothing: the duration, the summary and the business key are as without a session.
- It goes to the category `tenavu.logger.debug`, **at log4j level `DEBUG`**: it shows only when that category has DEBUG enabled (in `log4j2.xml` or in Runtime Manager), so the two switches agree and a tool that drops `DEBUG` still drops it. The deployment warns when a session is on and the category does not have DEBUG enabled.
- Expiry required, at most 24 hours ahead; at most 10 values; at most 1,000 extra lines for each value in each running instance.

## Capabilities

### New Capabilities

- `debug-session`

### Modified Capabilities

- `automatic-events`: an automatic event reads the payload and the request headers, only for the extra line of a matched execution.

## Impact

`Settings`, `TracePointFields` inputs, `LogOperations`, `OutboundCall`, automatic events, the state kept for an execution. Tests, README, `docs/architecture.md`, `docs/performance.md`, the contract pin. No new dependency.

## Out of scope

- Turning it on without a restart, or from outside the application's properties.
- Past requests: a property change restarts the application on CloudHub.
- Matching on any other header or field; `TRACE` extras.
- A stack trace from automatic events (they write no `error` point); a payload over the size limit (the line has the rest and `tenavu.truncated`).
- Passing the session to the next application: each has its own properties (the business key and the correlation id travel, so the same values work there).

## Implicit requirements

- Errors and invalid input: values without `until`, an `until` that does not follow the contract's grammar or is over 24 hours ahead, or more than 10 values stop the deployment. A past `until` turns the session off with one warning, so a later restart never fails.
- Limits: 24 hours, 10 values, 1,000 lines for each value and instance (the count restarts with the application), matched executions held in bounded memory like the business key.
- Repetition and idempotency: no extra line for an event already written at `DEBUG` or `TRACE`, or with nothing to add.
- Concurrency: the mark is carried like the business key; the line count is atomic.
- Security: whoever changes the application's properties turns it on, but a caller can send a configured value: the correlation id arrives in a header, a business key is adopted from `x-tenavu-business-key` in the `process` and `system` layers, and `client_id` is not a secret. Such a caller gets extra masked lines for its own requests, at most 1,000 for each value, and cannot read them. The values are never written to a warning. README says so.
- Logs and observability: one warning at deployment says a session is on (how many values, until when, never the values), and one when the category is not at `DEBUG`; one when a value reaches its cap. A query that counts events filters on `tenavu.debug_session`.

## Decided with the owner (2026-12-05)

One extra `DEBUG` line with the original unchanged; own category; expiry required, 24 hours and 10 values; payload only with `tenavu.payload.enabled=true`. Changed after the spec review, to be confirmed at G1: the category is written at log4j `DEBUG` (it was `INFO`), and the cap is for each value.

## Open questions for G1

1. The category is written at log4j `DEBUG`, not `INFO`. At `INFO` the line would show with the default configuration, but CloudHub's viewer and any filter that keys on the level would treat a line with a payload as `INFO`, and the floor's wording ("never at `INFO` or above") would have to be reread as the event's severity. Cost of `DEBUG`: one more step (the category at `DEBUG`, in `log4j2.xml` or Runtime Manager), and the deployment warns when it is missing. Recommended: `DEBUG`.
2. At most 1,000 extra lines for each value and instance. Recommended: yes. A caller that sends a configured value can use up its own value, not the others.
3. A caller-chosen value turns the session on for that caller's own requests (correlation id, adopted business key). Recommended: accept and document, with the cap; no restriction of adopted keys.
4. `client_id` is read at the start whatever the level of the start's own category, as the business key is (and only while `tenavu.logger.debug` has DEBUG enabled), so it matches also when `tenavu.logger.server` is quiet. Recommended: yes; the cost is reading one header at each start while a `client_ids` value is set.

## Documentation

`README.md` (properties, the extra line, the log4j category, abuse, size, what automatic events add), `docs/architecture.md`, `docs/performance.md`. After merge: vault `10-personal/projects/mulesoft/tenavu/_index.md` and `reference/contrato.md`.
