# Proposal

## Why

Following one order means collecting many lines (SW-331). The "canonical log line" of Stripe and the wide events of Honeycomb answer with one line: the end of the execution says what happened. The connector already sees the stages, the calls and the error. Whoever reads that line, a person or an AI, must also be able to go to the place in the code (owner, 2026-12-05): today an automatic end says only `failure`.

"Contract" means `tenavu/tenavu-contract` section 1. It gains the field `tenavu.summary`, changed first in its own pull request, with its schema and vectors.

## What Changes

- `server.end` and `consumer.end` carry `tenavu.summary`: the stages the execution went through, each call it made (connector, called system, status, duration, error type, file and line) and the execution's error (type, component path, file and line, and for a `scatter-gather` the type and place of each failed route). No message and no stack trace.
- On by default; `tenavu.summary.enabled=false` turns it off.
- At most 20 stages and 20 calls; the rest are counted. A failed call is kept even past 20. A path over 256 characters or another string over 64 is left out, never cut.
- It is the last thing dropped for size, after `tenavu.payload`, `tenavu.content` and `exception.stacktrace`: first its stages, then successful calls, then the other calls, then the causes, so the error's location stays.

An end line would add:

```json
"tenavu.summary": {
  "stages": ["payment_received", "card_authorisation"],
  "calls": [{"tenavu.connector": "http", "server.service.name": "payments-api", "http.response.status_code": 201,
             "tenavu.duration_ms": 12, "tenavu.component.path": "post-orders/processors/1", "code.file.path": "orders.xml", "code.line.number": 31}],
  "error": {"error.type": "MULE:EXPRESSION", "tenavu.component.path": "post-orders/processors/3", "code.file.path": "orders.xml", "code.line.number": 48}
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
- Limits: 20 stages and 20 calls for each execution, 256 characters for a path, 64 for another string, 5 causes, 20,000 entries across all executions (a few MB at most, to be measured).
- Repetition and idempotency: each attempt of a retried call is a call; a stage repeated in sequence is written once.
- Concurrency: parallel branches record into the same execution; the order is the order in which they finished.
- Security: values are held as given, in memory only, and masked once when the end is built. No error message or stack trace: Mule's descriptions quote values, URLs and file paths.
- Logs and observability: this is the product.

## Decided with the owner (2026-12-05)

On by default, a property turns it off, at most 20 calls, inside the 7168 bytes and dropped after payload, content and stack trace.

## Checked on Mule CE 4.9.0 and 4.11.0 (spike, 2026-12-05)

A failed flow's notification carries the error with its type, description and failing component, which resolves to file and line, in every case tried (expression, private flow, sub-flow, connector, `scatter-gather`, error inside a handler). For a `scatter-gather` the real types and places are only in the child errors. Not tried: standalone or CloudHub runtime, sources other than HTTP, `parallel-foreach`, `until-successful`, `async`, APIkit.

## Settled by the contract (tenavu-contract#20, approved 2026-12-05)

Contract section 1, "Summary", owns the shape and rules. Beyond this proposal: size drops go by group, causes before the whole summary; the first end with a duration carries and releases the summary; at the memory bound the eldest execution's record is dropped.

## Open questions for G1

1. A call is recorded even when its own events are below the log level (calls at `WARN`, the summary still lists them). Recommended: yes; it is what makes the one line useful in production. It makes a call inside `log-request` read its status also when nothing of the call is written.
2. The shape: one nested object `tenavu.summary`, not flat fields. Recommended: nested; a log tool keeps the list of calls together.
3. An execution with no stage, call or error has no `tenavu.summary`. Recommended: yes, the line stays small.
4. A call is only seen through `log-request` or the automatic calls; others do not appear, and the README says so. This is a limit of the first version. Recommended: yes.
5. No error message in the summary. A DataWeave error quotes the value and the script, an HTTP error the URL with its query, and `outbound-request-logging` already forbids a call's error description; the detectors would not catch a password or a token in that text. Type, file and line find the code; a developer who wants the message logs the `error` event. Recommended: no message in the first version.
6. An error handled by `on-error-continue` gives an automatic end with no `error` (a traced call that failed still shows in `calls`; a handled expression error leaves no place). The README says so, and a handler that logs `server.end` or the `error` event gives it. Recommended: accept for the first version.

## Documentation

`README.md`, `docs/architecture.md`, `docs/performance.md`. After merge: vault `10-personal/projects/mulesoft/tenavu/_index.md` and `reference/contrato.md`.
