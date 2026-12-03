# Proposal

## Why

A Mule application that wants to log an outbound call writes a logger before it, another after it and a timer in a variable, and gets nothing when the call fails. tenavu-logger has the event and the masking; it lacks the scope that does this around any processors.

"Contract" means `tenavu/tenavu-contract` `docs/contract.md` and `schemas/log-event.schema.json`.

## What Changes

- A new scope, `tenavu-logger:log-request`, that wraps the processors of an outbound call.
- It writes a `BEFORE_REQUEST` event before them and an `AFTER_REQUEST` event after them, with `tenavu.duration_ms`.
- When they fail, `AFTER_REQUEST` is written at `ERROR` with the duration and `error.type`, and the error goes on unchanged.
- Parameters: `level`, `message`, `eventName`, `processStage`, `attributes`.
- `tenavu-contract` adds the optional field `tenavu.duration_ms` ([tenavu-contract#8](https://github.com/tenavu/tenavu-contract/pull/8), merged first); the pin moves to it.

## Capabilities

### New Capabilities

- `outbound-request-logging`: the scope, its two events, the duration and what happens on failure.

### Modified Capabilities

- `log-operation`: the extension's public names include the scope.

## Impact

`LogOperations`, `LogEvent`, the copied contract files and their pin, MUnit suites, README, architecture, an ADR. No new dependency. `log` and `log-to-target` do not change.

## Out of scope

- Logging `content` or `payload` in the scope: use `tenavu-logger:log` inside or around it.
- Filling `http.*`, `url.*` or `exception.*` from the call or its error. The caller passes what it knows before the call in `attributes`, so the scope's events never carry a field of the response, such as its status code.
- `tenavu.outcome`: the scope has no parameter for it and `attributes` cannot hold `tenavu.*`.
- Separate messages, levels or attributes for the two events.
- Retries, timeouts or error mapping.
- `trace_id` and `span_id`; metrics.
- CI (SW-294), release and publication.

## Implicit requirements

- Errors and invalid input: requirement "Failed call"; requirement "Parameters of the scope"; logging never fails or replaces the call (requirement "Logging does not change the call").
- Limits: those of `log-operation` ("Event size", "Large input"). The scope sets no timeout: n/a, the connector inside owns it.
- Repetition and idempotency: requirement "Events around the call": each execution writes its own pair, also on each retry of an enclosing `until-successful`.
- Concurrency: requirement "Duration".
- Security: both events are masked as `log-operation` states; the error's description and message are never written (requirement "Failed call").
- Logs and observability: this is the product.

## Open questions

Each has the answer the spec is written with; gate 1 settles them.

1. The scope is named `log-request`. Alternative: `outbound-call`.
2. Parameters are `level`, `message`, `eventName`, `processStage`, `attributes`, evaluated once before the call and used by both events. Without `message` the bodies are `Request started` and `Request finished` (or `Request failed`). Alternative: separate parameters for the end event.
3. A failed call writes `AFTER_REQUEST` at `ERROR`, even when the flow later handles the error. Alternative: `WARN`.
4. `tenavu.duration_ms` stays in contract 1.0, a draft with nothing published. Alternative: contract 1.1 (its section 5 makes an optional field a minor version), and events say `1.1`.
5. No CloudHub check for this change: it adds no new way of reaching the runtime; MUnit on CE 4.9.0 covers it. Alternative: one throwaway deployment with the trial.
6. An `error.type` the caller puts in `attributes` is dropped from both events of the scope. Alternative: keep it on `BEFORE_REQUEST` and on success.

## Documentation

`README.md`, `docs/architecture.md`, a new ADR in `docs/adr/`; after merge, the tenavu home and a spike note in the brain vault.
