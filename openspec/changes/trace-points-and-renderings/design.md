# Design

## Context

Bruno's decisions of 2026-12-04 (fifteen questions, each answered "as recommended"):

1. The `text` rendering writes the human line as the message and the fields in the MDC; `json` stays the default.
2. The contract amends 1.0 (draft) instead of a 2.0.
3. Trace points `<kind>.<phase>` after OpenTelemetry SpanKind; the error connector's `EXCEPTION` becomes `error`.
4. The automatic context comes from optional parameters with default expressions; the developer writes `tracePoint` and `message`.
5. Whole-flow duration from a bounded in-memory map keyed by the Mule event id; the status from a `status` parameter defaulting to `vars.httpStatus`.
6. `tenavu.client.id` from the header `client_id`; `peer` becomes `server.service.name` (OpenTelemetry's replacement for `peer.service`).
7. `tenavu.log.format=json|text`, default `json`; `log-to-target` always returns the JSON.
8. The spec lives here; the contract has its own pull request; both are approved together at gate 1.
9. to 14. `audit-logging-lib`: integration type, generic events, outcomes and its error builders map to trace points (contract section 4); composite errors go to `tenavu-errors` (SW-325); the payments example sets `processStage`.
15. The scope finds its connector from its children at the first execution; no interceptor in this change (SW-324).

Measured on 2026-12-04 (vault evidence after merge; the session notes hold the raw results):

- Mule CE 4.11.0 standalone exports logs over OTLP: Body is the message, every MDC entry an attribute with its key unchanged, all values strings; the runtime adds `correlationId`, `processorPath` and thread attributes; the resource `service.name` is `mule-container`. Restoring the MDC after the write leaves later lines clean; an AsyncLogger keeps the fields.
- Mule CE 4.9.0, MUnit embedded: `ConfigurationComponentLocator` (public, `@Inject`) gives every child of the scope with `namespace:name` in 143 to 464 µs, once. After `file:write` or `vm:publish` the result's attributes are still those of the earlier HTTP call: only an operation that returns a message (`http:request`) gives its own. The error type's namespace is always right.

## Goals / Non-Goals

**Goals:** the contract's trace points, filled by the connector; the two renderings; a stated overhead.
**Non-Goals:** see proposal.md "Out of scope".

## Decisions

### Context through parameters with default expressions

The SDK gives an operation no access to the Mule event beyond `CorrelationInfo` and `ComponentLocation`. A parameter whose default is `#[attributes]`, `#[payload]`, `#[error]` or `#[vars.httpStatus]` hands over references: nothing is read until the operation decides to. They sit in an "Advanced" tab, so the visible XML stays `tracePoint` and `message`. Each trace point reads only what its row of the contract needs. Rejected: one DataWeave default building a map (it would read every field on every call); an interceptor (SW-324).

Readers of foreign classes (`HttpRequestAttributes`, `HttpResponseAttributes`, the source attributes of a consumer) are not on the extension's class path. The context reader calls their public getters by name (`getMethod`, `getListenerPath`, `getHeaders`, `getStatusCode`), with the `Method` cached per class; `getHeaders` returns mule-api's `MultiMap`. A class without the getter gives no field. `tenavu.trigger` and `messaging.system.name` come from the source of the flow that writes `consumer.start`: `ConfigurationComponentLocator` gives `<flow>/source` with its `namespace:name` (`scheduler` is `timer`; `jms`, `anypoint-mq`, `amqp`, `vm`, `kafka`, `ibm-mq` are `messaging` with that `messaging.system.name`; `email` is `email`; `file`, `sftp`, `ftp` are `file`; anything else `other`), once per flow and cached. A `consumer.start` in a flow without a source (reached by `flow-ref`) is `other`. If the SDK refuses a parameter named `error`, it becomes `muleError` (checked by `SchemaIT`).

### Sizes and media types without reading

`TypedValue.getByteLength()` and the data type's media type, which the runtime already holds; for `server.start` the `Content-Length` header when the length is not known. Nothing calls a stream.

### The start map

`server.start` and `consumer.start` put `System.nanoTime()` under `CorrelationInfo.getEventId()`; `server.end` and `consumer.end` remove it and compute the duration. A synchronised access-ordered `LinkedHashMap` of at most 10,000 entries (one application's in-flight requests; about 1 MB), dropping the eldest. Rejected: `ConcurrentHashMap` with no bound (an end that never comes leaks); Caffeine (a new bundled dependency for one map); decoding the time from the event id (an implementation detail of Mule). Limitation, documented: the end must be written in the same flow or its error handler.

### Finding the connector of the scope

At its first execution, the scope lists the locations under its own (`<location>/processors/`) and takes the first one of type `OPERATION`: its namespace is `tenavu.connector`. Cached per location. When that operation is `publish` of a messaging connector (`jms`, `anypoint-mq`, `amqp`, `vm`, `kafka`, `ibm-mq`), the scope writes one `producer.send` after the call instead of the pair. The response fields (`http.response.status_code`, headers) are read from the result only when the connector is `http`: for other connectors the result may carry an earlier call's attributes.

### Rendering after the event

The event is built, masked and limited as today; a renderer turns the final map into the `json` line or the `text` line. `log-to-target` returns the JSON whatever the property. In `text`, the MDC is set from the same map just before `Logger.info(...)` and restored in `finally` to its previous copy, so Mule's own entries survive. Values go into the MDC as text because log4j2's thread context holds strings. Rejected: a log4j2 layout (it would need the application's `log4j2.xml` to change, and `target` would not get it).

### Light by rule

Every DEBUG extra is built only inside `isDebugEnabled()`; with the level off, `log` returns before building anything (as today). The benchmark (JMH, test scope, `mvn -Pbench verify`, not in CI) measures per event: the JSON event at INFO with and without context, the `text` line with and without MDC, and DEBUG with headers and a 4 KB payload; plus an MUnit loop of 10,000 flows (no logger, `logger` core, `log` json, `log` text) for the cost inside a runtime. Results and the machine go to `docs/performance.md`.

## Risks / Trade-offs

- Default expressions are evaluated on every call, even when the level is off. Mitigation: they are plain references; the benchmark measures them, and the README says how to switch them off (set them to `#[null]`).
- Calling getters by name can break when a connector renames one. Mitigation: a missing getter leaves the field out; the MUnit suites run the real HTTP and File connectors.
- The start map holds one entry per in-flight event; a flow that never writes its end keeps its entry until 10,000 newer ones push it out.
