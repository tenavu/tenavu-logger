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

Readers of foreign classes (`HttpRequestAttributes`, `HttpResponseAttributes`, the source attributes of a consumer) are not on the extension's class path. The context reader calls their public getters by name (`getMethod`, `getListenerPath`, `getHeaders`, `getStatusCode`), with the `Method` cached per class; `getHeaders` returns mule-api's `MultiMap`. A class without the getter gives no field. `tenavu.trigger` and `messaging.system.name` come from the source of the flow that writes `consumer.start`: `ConfigurationComponentLocator` gives `<flow>/source` with its `namespace:name` (`scheduler` is `timer`; `jms`, `anypoint-mq`, `amqp`, `vm`, `kafka`, `ibm-mq` are `messaging` with that `messaging.system.name`; `email` is `email`; `file`, `sftp`, `ftp` are `file`; anything else `other`), once per flow and cached. A `consumer.start` in a flow without a source (reached by `flow-ref`) is `other`. `messaging.destination.name` comes, for `vm` only, from `VMMessageAttributes.getQueueName()` (mule-vm-connector 2.0.1, checked with `javap`); other brokers follow in their own card, each with a test (Bruno, gate 1). `messageAttributes`, `error` and `status` are `Object` parameters and `payload` a `TypedValue<Object>`, so no coercion error reaches the flow; `status` is used when it is an integer from 100 to 599 or a string of three digits in that range. If the SDK refuses a parameter named `error`, the build fails at task 4.1 and the name goes back to Bruno before any other is chosen.

### Sizes and media types without reading

`TypedValue.getByteLength()` and the data type's media type, which the runtime already holds; for `server.start` the `Content-Length` header when the length is not known. Nothing calls a stream.

### The start map

`server.start` and `consumer.start` put `System.nanoTime()` under `CorrelationInfo.getEventId()` (replacing an earlier start of the same id); `server.end` and `consumer.end` remove it and compute the duration. Both touch the map before the level check, so a disabled end still forgets its start; the first eviction of the application logs one warning and later ones log nothing. A synchronised access-ordered `LinkedHashMap` of at most 10,000 entries (one application's in-flight requests; about 1 MB), dropping the eldest. Rejected: `ConcurrentHashMap` with no bound (an end that never comes leaks); Caffeine (a new bundled dependency for one map); decoding the time from the event id (an implementation detail of Mule). Observed on CE 4.9.0 (MUnit and an HTTP listener flow, 2026-12-04, `CorrelationInfo.getEventId()` and the identity of the map printed at each point): (1) the runtime makes one instance of the operations class for each processor, so the map is a static of the class (the extension's class loader is the application's own: one map for each application); (2) an error handler of a flow runs under the same event id as the flow, so the `server.end` of an error handler finds its start; (3) a flow reached by `flow-ref` runs under a child event whose id is the caller's id followed by `_<digits>` (`X_2026768930_861153100` in the test, `X_2026768930_861153100_961299880` in the referenced flow). Keyed by its own id alone, an end in a referenced flow would find no start, so an end that finds no start under its own id looks again without its last `_<digits>`, nearest ancestor first, and takes the first start it finds: a flow reached by `flow-ref` also gets the duration of its caller's request. An id that is not an extension of a start's id never matches it. If a later runtime changes the id format, such an end has no duration and the field is left out, as for any end without a start.

### Finding the connector of the scope

At its first execution, the scope lists the locations under its own (`<location>/processors/`), orders them by their numeric processor indexes, depth-first, and takes the first operation whose namespace is not `mule`, `ee` or `tenavu-logger` (core and EE processors such as `set-payload` and `ee:transform` are operations too): its namespace is `tenavu.connector`, and its `ComponentLocation` gives `getFileName()`, `getLineInFile()` and the path for the call's location. What an error handler inside the scope runs is not the call and is skipped. Measured on CE 4.9.0: `ComponentLocation.getLocation()` of the scope is the prefix of its children's (`located-call/processors/0/processors/0`), and the runtime makes one instance of the operations class for each processor, so the cache is per instance and per scope. Cached per location, so the location costs nothing per event. When that operation is `publish` of a messaging connector (`jms`, `anypoint-mq`, `amqp`, `vm`, `kafka`, `ibm-mq`), the scope writes one `producer.send` after the call instead of the pair. The response fields (`http.response.status_code`, headers) are read from the result only when the connector is `http`: for other connectors the result may carry an earlier call's attributes.

### The failing component

`org.mule.runtime.api.message.Error.getFailingComponent()` (mule-api, a default method) returns a `String` that may be null, in a format the runtime does not publish. The error point takes as the path the text before the first ` @ ` (all of it when there is none), parses it with `Location.builderFromStringRepresentation`, and asks `ConfigurationComponentLocator.find(Location)` for the component: its `ComponentLocation` gives `getFileName()` and `getLineInFile()`, and the path is `tenavu.component.path`. A null, unparseable or unknown path leaves the three fields out without a warning, because an error handler may run on every request. Observed on CE 4.9.0 (MUnit, 2026-12-04, a `file:read` of a missing file inside a `try`, logged from its `on-error-continue`): `failing-flow/processors/0/processors/0 @ tenavu-logger-connector-test-application:temp-observe-test-suite.xml:26 (Read a missing file)`. The text before ` @ ` is the location path; the same run gave `tenavu.component.path` `failing-flow/processors/0/processors/0`, `code.file.path` `temp-observe-test-suite.xml` and `code.line.number` `26` from `ConfigurationComponentLocator`, so the parser below holds (DES-4). `Error.getDslSource()` gave the element's XML text, not used. Rejected: reading file and line from the string itself (an unpublished format twice over).

### Rendering after the event

The event is built, masked and limited as today; a renderer turns the final map into the `json` line or the `text` line. `log-to-target` returns the JSON whatever the property. In `text`, the MDC is set from the same map just before `Logger.info(...)` and restored in `finally` to its previous copy, so Mule's own entries survive. Values go into the MDC as text because log4j2's thread context holds strings. Rejected: a log4j2 layout (it would need the application's `log4j2.xml` to change, and `target` would not get it).

### Light by rule

Every DEBUG extra is built only for an event written at DEBUG or TRACE whose level is enabled; with the level off, `log` returns before building anything (as today), after the start map. The text rendering's nested lines are built only inside `isDebugEnabled()`. The benchmark (JMH, test scope, `mvn -Pbench verify`, not in CI) measures per event: the JSON event at INFO with and without context, the `text` line with and without MDC, and DEBUG with headers and a 4 KB payload; plus an MUnit loop of 10,000 flows (no logger, `logger` core, `log` json, `log` text) for the cost inside a runtime. Results and the machine go to `docs/performance.md`.

## Risks / Trade-offs

- Default expressions are evaluated on every call, even when the level is off. Mitigation: they are plain references; the benchmark measures them, and the README says how to switch them off (set them to `#[null]`).
- Calling getters by name can break when a connector renames one. Mitigation: a missing getter leaves the field out; the MUnit suites run the real HTTP and File connectors.
- The start map holds one entry per in-flight event; a flow that never writes its end keeps its entry until 10,000 newer ones push it out.
