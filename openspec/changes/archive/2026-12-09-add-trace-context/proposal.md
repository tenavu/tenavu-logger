## Why

An event cannot be tied to a distributed trace: `trace_id` and `span_id` are never written. The contract (section 1, field table) asks for them when the runtime gives a connector a supported way to read them. The Mule SDK has one, `DistributedTraceContextManager` (SW-372).

Measured on 2026-12-09 with a temporary operation parameter in `log` and `log-request` (`log-json` was not measured):

| Runtime | What the SDK gave |
|---|---|
| Mule CE 4.9.0, trace export on | nothing |
| Mule CE 4.11.7, export off | nothing |
| Mule CE 4.11.7, export on | a W3C `traceparent` in `log` and `log-request`; for each sampled one, the trace id and span id were among those exported, the span of the logger's own element included. An unsampled one (flag `00`) had the trace id of the `traceparent` header the calling request carried (3 of 3 across an HTTP hop) |

## What Changes

- `log`, `log-json` and `log-request` write `trace_id` and `span_id` from the `traceparent` the runtime gives them, and nothing when it gives none.
- No new element, attribute or property; no change for an application without trace export.

## Capabilities

### New Capabilities

- `trace-context`: the trace and span ids of an event.

### Modified Capabilities

- `log-operation`: "Minimal call" has no `trace_id` only when the runtime gives none.

## Out of scope

- Automatic events, automatic flow ends included: the connector writes them from runtime notifications and interceptions, which receive no `DistributedTraceContextManager`.
- `tracestate`, trace flags, setting span names or attributes, and creating or propagating a trace.
- Other connectors writing the ids.

## Depends on

A pull request in `tenavu-contract`, before the code: its field table says only "inside a trace, when readable". It gains: the ids of an unsampled trace are written; an invalid or all-zero value gives none; `span_id` is the span of the element that writes the event.

## Open questions

1. Write the ids of a trace the sampler did not take (flag `00`)? **Recommended: yes.** They are the ids the runtime propagates, so they still tie the events of one trace together; the trace backend will not have it. The spec below is written for yes; a no removes the "Not sampled" scenario.

## Implicit requirements

1. Errors and invalid input: requirement (a value that is not a valid `traceparent`, or a failed read, writes no id and never fails the flow).
2. Limits: n/a, two fields of fixed size.
3. Repetition and idempotency: n/a, a read with no state.
4. Concurrency: n/a, read from the runtime for the event being written, nothing kept.
5. Security: a limit to document. The trace id arrives from the caller, so a caller can choose it and join or pollute a trail; it is fixed-size hex and exposes nothing. An application still cannot set the ids through `attributes` (log-operation, "Rejected entries").
6. Logs and observability: this change is that.

## Documentation

`README.md` (the fields), `docs/limits.md` (replaces "`trace_id` and `span_id` are not written"; a caller chooses the trace id; automatic events carry none while the application's own do; not verified on an EE runtime), `docs/testing.md` (the runtimes). Vault: the project's `_index.md` summary after the merge, if it lists the limit.
