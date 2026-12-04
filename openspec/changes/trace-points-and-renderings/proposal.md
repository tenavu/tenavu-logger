# Proposal

## Why

On CloudHub 2.0 (2026-12-04, `payments-app` of `tenavu-examples`) the events are hard for a person to read and thin where it matters: a `START` line of about 1 KB where the useful part is a tenth, an `AFTER_REQUEST` that does not say what was called or what it answered, and an `EXCEPTION` that the application had to fill by hand. Each trace point should carry its own context, so the developer writes only the message, and a person should get a line they can read.

"Contract" means `tenavu/tenavu-contract` `docs/contract.md` and `schemas/log-event.schema.json` as amended by [tenavu-contract#14](https://github.com/tenavu/tenavu-contract/pull/14) (section 1, "Trace points", "Durations", "Outcome", "Renderings"; section 4, the `audit-logging-lib` table). The decisions behind it are Bruno's (2026-12-04, fifteen answers) and are listed in design.md.

## What Changes

- **BREAKING** `tracePoint` takes the contract's new values (`server.start`, `server.end`, `consumer.start`, `consumer.end`, `client.start`, `client.end`, `producer.send`, `internal`, `error`); the old ones are gone. Nothing is published, so no migration path.
- `log` and `log-to-target` fill the fields of the trace point they are given, from what the Mule event already holds: three new optional parameters with default expressions (`messageAttributes` = `#[attributes]`, `error` = `#[error]`, `status` = `#[vars.httpStatus]`) and a default for the existing `payload` (`#[payload]`).
- `server.end` and `consumer.end` carry the duration of the flow, from the `server.start` or `consumer.start` of the same Mule event, held in a bounded in-memory map.
- `log-request` writes `client.start` and `client.end`, or one `producer.send` when it wraps a messaging publish; it finds the connector inside it and that operation's location (file, line, path) at the first execution (`ConfigurationComponentLocator`) and takes a new `peer` parameter (`server.service.name`).
- `error` carries the failing processor's location; with `service.version` a later diagnosis tool can open the code behind a line, and errors group by service, `error.type` and location.
- An event written at DEBUG or TRACE also carries the listed headers, the redacted query, the masked payload (with `tenavu.payload.enabled`) or the stack trace, by trace point; an event at INFO or above never reads them (the contract's floor).
- Two renderings by the property `tenavu.log.format`: `json` (default) and `text`; `text` also fills the log4j2 MDC while the line is written. `log-to-target` returns the JSON.
- A benchmark states the cost per event at INFO and DEBUG, for both renderings.
- The contract pin moves to the merged commit of tenavu-contract#14.

## Capabilities

### New Capabilities

- `trace-point-context`: what each trace point fills by itself, what DEBUG adds, the durations and the outcome.
- `event-rendering`: the two renderings, the property and the MDC.

### Modified Capabilities

- `log-operation`: the new parameters and trace point values; `payload` defaults to the message payload and is written only on `server.*` and `consumer.*`; the size limit is measured on the JSON whatever the rendering.
- `outbound-request-logging`: the new trace points, `peer`, the connector, `producer.send` and the response's fields.

## Impact

`LogOperations`, `LogEvent`, `OutboundCall`, `ContentReader`, a new renderer and context reader, the copied contract files and their pin, the MUnit suites, README, `docs/architecture.md`, an ADR for the automatic context and one for the renderings, `docs/performance.md`. No new runtime dependency; JMH in test scope for the benchmark. The `tenavu-examples` payments app moves to the new names in its own pull request.

## Out of scope

- A processor interceptor that logs calls without the scope, and the whole-flow duration from the event's received time: SW-324.
- Salesforce composite errors (`partial` inside a 200): SW-325, `tenavu-errors`.
- The URL or host of an outbound call (not public API); response headers on `server.end` (the listener builds them after the flow). The contract asks for neither.
- `trace_id` and `span_id`; metrics; OTLP export by the connector itself.
- CloudHub 2.0 on Mule 4.11+: the trial org runs 4.9.17; the text rendering and its MDC are verified there only as console lines.

## Implicit requirements

- Errors and invalid input: a failure while reading the context leaves that field out and never fails the flow (requirement "Context never fails the flow"); a wrong `tenavu.log.format` or `tenavu.log.headers` fails the deployment (requirements "Rendering property", "Header allow-list").
- Limits: the event limits of `log-operation` apply before rendering; the start map holds at most 10,000 starts (requirement "Flow duration"); bodies at DEBUG at most 1 MiB ("Large input").
- Repetition and idempotency: a second `server.start` in the same event replaces the start; an end without a start writes no duration.
- Concurrency: starts are keyed by the Mule event id; overlapping events never share one (requirement "Flow duration"); the MDC is restored after each write (requirement "MDC in the text rendering").
- Security: every new field goes through the masking of `log-operation`; `url.query` redacts floor-name parameters; the header allow-list never lets a floor-name header through (contract floor).
- Logs and observability: this is the product; the benchmark states the overhead.

## Open questions

None left: Bruno answered all fifteen on 2026-12-04 and approved these details at gate 1 the same day:

1. Parameter names `messageAttributes`, `error`, `status`, `peer`. Alternative: `inboundAttributes`, `httpStatus`, `calledService`.
2. `tenavu.payload` is written by `log` only on `server.*` and `consumer.*` (the scope writes the call's bodies) now that `payload` defaults to the message payload. Alternative: keep it on every event when DEBUG and `tenavu.payload.enabled` (every DEBUG line would carry the payload).
3. `tenavu.log.headers` default `content-type,accept,user-agent,x-correlation-id`.
4. The start map is an LRU of 10,000 entries per application; an evicted start gives a `server.end` without a duration, and only the first eviction warns.

Two points the spec review raised and one addition of Bruno's. Bruno approved all seven as recommended at gate 1 (2026-12-04); the spec encodes them:

5. DEBUG details follow the event's own level (an `error` written at ERROR has no stack trace; a `server.start` at INFO has no body), because the contract's floor says `tenavu.payload` and `exception.stacktrace` never appear at INFO or above. Alternative: follow the logger's level, which needs the floor loosened in contract §2 and the schema (a major change of meaning, and the schema could no longer check it). Recommended: the event's level, as written.
6. `messaging.destination.name` on `consumer.start` (Bruno's answer 9): no public API gives it for every broker; each connector's attributes class has its own getter. Recommended: the VM listener's queue now (tested in MUnit), the others in a follow-up card once each has a test; "Consumer start" and its "VM listener" scenario carry the queue name and task 4.3 tests it. Alternative: none in this change.
7. Location (`code.file.path`, `code.line.number`, `tenavu.component.path`) on `error` and on `client.*` and `producer.send`, found at deployment (Bruno's addition, 2026-12-04, for a diagnosis tool and error grouping). Not on the other points: `tenavu.flow.name` already places them, and a location on every line would add about 80 bytes to each.

## Documentation

`README.md` (parameters, trace points, renderings, properties), `docs/architecture.md`, two ADRs in `docs/adr/`, `docs/performance.md` (new). After merge, in the brain vault: the tenavu home, the contract pointer note and the two spike notes of 2026-12-04 (evidence).
