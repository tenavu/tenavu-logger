# Proposal

## Why

Following one order means collecting many lines (SW-331). The "canonical log line" of Stripe and the wide events of Honeycomb answer with one line: the end of the execution says what happened. The connector already sees the stages, the calls and the error.

"Contract" means `tenavu/tenavu-contract` section 1. It gains the field `tenavu.summary`, changed first in its own pull request, with its schema and vectors.

## What Changes

- `server.end` and `consumer.end` carry `tenavu.summary`: the stages the execution went through, each call it made (connector, called system, status, duration, error type) and the error type of the execution.
- On by default; `tenavu.summary.enabled=false` turns it off.
- At most 20 stages and 20 calls; the rest are counted. A string over 64 characters is left out, never cut.
- It is the last thing dropped for size, after `tenavu.payload`, `tenavu.content` and `exception.stacktrace`.

An end line would add:

```json
"tenavu.summary": {
  "stages": ["payment_received", "card_authorisation"],
  "calls": [{"tenavu.connector": "http", "server.service.name": "payments-api", "http.response.status_code": 201, "tenavu.duration_ms": 12}],
  "error.type": "APP:DECLINED"
}
```

## Capabilities

### New Capabilities

- `execution-summary`

### Modified Capabilities

- None: the start kept for the duration (`trace-point-context`) now holds the summary too, and nothing is masked below the level (`log-operation`).

## Impact

The state kept between a start and its end grows; `LogEvent` (the field and its drop), `LogOperations`, `OutboundCall` and the automatic events record into it. Unit and MUnit tests, README, `docs/performance.md`, the contract pin. No new dependency.

## Out of scope

- A summary on any other trace point, or for an execution with no start the connector saw.
- Application-defined entries; payload, content or messages in the summary.
- Joining the summaries of several applications (the business key does that in the log tool).

## Implicit requirements

- Errors and invalid input: a wrong property value stops the deployment; a summary that cannot be built is left out with a warning.
- Limits: 20 stages and 20 calls for each execution, 64 characters for each string, 20,000 entries across all executions (a few MB at most, to be measured).
- Repetition and idempotency: each attempt of a retried call is a call; a stage repeated in sequence is written once.
- Concurrency: parallel branches record into the same execution; the order is the order in which they finished.
- Security: values are held as given, in memory only, and masked once when the end is built.
- Logs and observability: this is the product.

## Decided with the owner (2026-12-05)

On by default, a property turns it off, at most 20 calls, inside the 7168 bytes and dropped after payload, content and stack trace.

## Open questions for G1

1. A call is recorded even when its own events are below the log level (calls at `WARN`, the summary still lists them). Recommended: yes; it is what makes the one line useful in production. It makes a call inside `log-request` read its status also when nothing of the call is written.
2. The shape: one nested object `tenavu.summary`, not flat fields. Recommended: nested; a log tool keeps the list of calls together.
3. An execution with no stage, call or error has no `tenavu.summary`. Recommended: yes, the line stays small.
4. A call is only seen through `log-request` or the automatic calls; others do not appear, and the README says so. Recommended: yes.

## Documentation

`README.md`, `docs/architecture.md`, `docs/performance.md`. After merge: vault `10-personal/projects/mulesoft/tenavu/_index.md` and `reference/contrato.md`.
