# Architecture

One Maven module, `com.tenavu:tenavu-logger-connector`, packaged as a Mule extension (Java SDK,
minimum runtime 4.9, Java 17). It holds the operations, the scope around outbound calls, the
automatic events, the execution
summary, the trace
point context (what each trace point fills from the Mule event), the JSON line and the data policy
engine, which has no Mule types.

## Context

```mermaid
flowchart LR
  app["Mule application<br/>flows, tenavu/*.yaml, properties"]
  connector["tenavu-logger<br/>operations, scope and data policy engine"]
  company["Company jar<br/>policies and packs"]
  contract["tenavu-contract<br/>schemas, vectors, uk pack"]
  logs["Application's log4j2<br/>logger tenavu.logger and its children"]
  app -- "log, log-json, log-request" --> connector
  app -- "policy and properties" --> connector
  company -- "extends, packs" --> connector
  contract -. "pinned copies" .-> connector
  connector -- "one masked event: a JSON line" --> logs
```

The dotted line is not a run-time call: the copies are made at development time.

## Main flow

At deployment, each operation element reads the properties; the first one loads the policy:

```mermaid
sequenceDiagram
  participant R as Mule runtime
  participant O as LogOperations
  participant P as Policies
  participant D as DataPolicy
  R->>O: initialise()
  O->>P: of(application class loader, properties)
  P->>D: load() (first time only)
  D-->>P: policy (or PolicyException: the deployment fails)
```

On each call of `log`:

```mermaid
sequenceDiagram
  participant F as Flow
  participant O as LogOperations
  participant S as FlowStarts
  participant K as BusinessKeys
  participant T as TracePointFields
  participant E as LogEvent
  participant C as ContentReader
  participant D as DataPolicy
  participant G as Categories
  participant W as EventWriter
  participant L as logger of the category
  F->>O: log(tracePoint, message, ...) with messageAttributes, error, status, payload
  O->>S: start or end of the flow, and the stage (before the level check)
  S-->>O: on an end, the duration and what was recorded
  O->>T: trail(event id, trace point, businessKey, messageAttributes) (before the level check)
  T->>K: take, replace, find or end the business key
  O->>G: operation(trace point, loggerCategory)
  G-->>O: the event's logger
  O->>O: its level enabled? (log stops here if not)
  O->>T: derive(trace point, references, level)
  T-->>O: the fields of the trace point
  O->>E: build(context, level, fields)
  E->>D: maskAttributes(body, flow name, fields, attributes)
  E->>C: read(content), read(payload)
  C->>D: maskJson or mask
  E-->>O: the event: fields, and its JSON of at most 7168 bytes if it can be
  O->>W: write(event)
  W->>L: the JSON line; the thread context is not touched
```

The parameters `messageAttributes`, `error`, `status` and `payload` arrive as references taken from the
Mule event by default expressions ([ADR 6](adr/0006-context-from-default-parameters.md)).
The business key is the one field that outlives its event: `server.start` and `consumer.start` take
the application's, or adopt the received one (`getHeaders` over HTTP, `getUserProperties` over JMS,
read by name through `ContextReader`), check it against the data policy and hold it under the Mule
event id. Every later event looks it up by that id and then by its ancestors', the same way an end
finds the start of its flow; the scope looks it up once, before the call. A key the policy would
change is never held. The DataWeave functions `TenavuLogger::businessHeaders` and
`businessProperties` (`TraceFunctions`) check what an application sends with the core policy only
(floor and neutral detectors): they have no application to ask.

`TracePointFields` reads only what its trace point needs, and the DEBUG extras (headers, query,
stack trace, payload) only for an event written at DEBUG or TRACE. `LogEvent` builds, masks and
limits the event once, the process stage normalised after masking; `EventWriter` then writes its
JSON ([ADR 8](adr/0008-json-only.md)).

Around an outbound call:

```mermaid
sequenceDiagram
  participant F as Flow
  participant O as LogOperations
  participant C as OutboundCall
  participant Ch as Chain (the call)
  participant L as logger of the category
  F->>O: log-request(parameters, processors)
  O->>O: the wrapped operation and its declared attributes type (once per scope)
  O->>O: the logger of both events, from the connector or loggerCategory
  O->>C: run(chain, callback)
  C->>L: client.start
  C->>Ch: process()
  alt success
    Ch-->>C: result
    C->>L: client.end, duration, the fields per connector the declared type allows
    C-->>F: the result
  else error
    Ch-->>C: error
    C->>L: client.end at ERROR, duration, error.type, the fields in the error's causes
    C-->>F: the same error (a connection failure: a new one with the same type)
  end
```

A connection failure is the one error the scope does not hand on as it is: Mule would type it as
the scope's own `TENAVU-LOGGER:CONNECTIVITY`, so `OutboundCall.passedOn` raises one connection
exception with the type the call raised (SW-336).

The logger of an event is a child of `tenavu.logger` (contract section 1, "Categories"):
`Categories` derives its name from the trace point and, for a call, the connector, or takes the
application's `loggerCategory`, and keeps each logger it looked up in a concurrent map. The names
come from the configuration only (the parameter takes no expression), so the map is bounded by it.
Every level check, the gate for reading the payload's size in the scope included, is made on that
logger, so a level set for one child is the level of those events.

A scope that wraps a messaging `publish` writes one `producer.send` in place of the pair.

## Automatic events

`registry-bootstrap.properties` makes the runtime build one `AutomaticRegistration` per
application, with or without an element of the extension ([ADR 10](adr/0010-automatic-events.md)).
With both switches off it stops there. Otherwise it loads what the operations load, into `Shared`,
the one class both use.

```mermaid
sequenceDiagram
  participant R as Mule runtime
  participant G as AutomaticRegistration
  participant F as AutomaticFlows
  participant X as Executions
  participant O as LogOperations
  participant C as AutomaticCalls
  R->>G: initialise(): switches, properties, policy
  R->>F: PROCESS_START (pipeline notification)
  F->>X: open execution, start held if the flow may log its own
  R->>C: around(call operation)
  C->>C: skip inside log-request; client.start, proceed, client.end
  O->>X: a hand-written start cancels the held one, an end is marked
  R->>F: PROCESS_END or PROCESS_COMPLETE with an error
  F->>X: remove; write the held start, then the end unless written by hand
```

- Only the execution a flow's own source starts is traced: the event's originating location is
  `<flow>/source`. A flow reached by `flow-ref` keeps its caller's.
- A hand-written point finds its execution by its event id or an ancestor's, the same walk as the
  flow starts and business keys.
- Which flows can log their own start is read once, at the first execution (`FlowModel`). It only
  decides how early the automatic start is written; the cancellation happens at run time.
- The call interceptor keeps nothing per call in its instances: the state of a call lives in what
  `around` returns. What it remembers across processors (the event ids inside each running
  `log-request`, dropped when it ends; the targeted requests waiting for a status) is in bounded
  maps.

The fields per connector come from the call's own result or error ([ADR 9](adr/0009-declared-attributes-type.md)):
the attributes after the call are read only as the wrapped operation's declared output attributes
type allows, read once per scope from the runtime's extension model; the result's
`StatementResult` gives a database's row count; the error's cause chain is walked once, at most 64
deep, for the failed HTTP response, the first `SQLException` and a SOAP fault. A scope that wraps
more than one operation of the contract's connectors writes only what is known before the call.

## Execution summary

`FlowStarts` holds, beside each start, a `Summary`: the stages and call entries of the execution,
under the outermost start of the event id, with the limits of one execution and a bound of 20,000
entries across them. The values are held as given. An execution has one summary: its held starts
share a closed flag, set when the summary is carried or dropped, and for a start made once none is
held the ids of the source events of the last 1,000 closed executions are remembered.
With no start held, a stage or a call returns before the map's lock; with the property off, none of
this is kept.

```mermaid
sequenceDiagram
  participant O as LogOperations / OutboundCall / AutomaticFlows
  participant S as FlowStarts
  participant Sm as Summary
  participant E as LogEvent
  participant D as DataPolicy (Masking)
  O->>S: stage, or call (Summary.entry of the call's fields), also below the level
  S->>Sm: record, up to the limits
  O->>S: take, at the end
  S-->>O: duration, and the record for the first end of the execution
  O->>Sm: of(record, the end's error, places)
  Sm-->>O: tenavu.summary before masking
  O->>E: build
  E->>D: maskAttributes, tenavu.summary leaf by leaf
  E->>Sm: drop(step), while the event is over the size
```

The end releases the record, and so does dropping its start. Nothing about the error is held: it is
read from the Mule error object when the end is built (`error` of a hand-written end,
`getEvent().getError()` on an automatic one), its location found as the `error` event finds it. A
call that finishes reads its fields once, for the summary and for its event; when the event is not
written they are read as at `INFO`. A failure to record drops that execution's summary rather than
write part of it.

## Debug session

`DebugSession` holds the session of the application, a static in `Shared` like the maps of starts
and keys: its configuration (`Config`, parsed from the properties at deployment, which stops the
deployment on a value it refuses), and an immutable `State` behind a `volatile` field (the logger
`tenavu.logger.debug`, `until` and, for each value, its count of lines and a once-only warning flag). The runtime loads
the properties once for each processor, so `configure` is idempotent for an equal configuration
(the counts survive) and warns once.

```mermaid
sequenceDiagram
  participant O as LogOperations / OutboundCall / AutomaticFlows / AutomaticCalls
  participant G as DebugSession (gate)
  participant B as BusinessKeys
  participant L as LogEvent
  participant W as logger tenavu.logger.debug
  O->>G: open(): the session is on, DEBUG is enabled, until has not passed
  G-->>O: false: nothing else is read (one check of a flag with no session)
  O->>B: the client mark of the execution, read at server.start
  O->>G: match(correlation id, business key, marks)
  G-->>O: Match, or none
  O->>G: ask(Match): a Ticket when one matched value is below its cap
  O->>L: extra(context, original severity, fields)
  L-->>O: Built, or null when DEBUG adds nothing
  O->>G: emit(Ticket, Built): commit counts each value, then write
  G->>W: the line at DEBUG
```

- **Gate first.** `open()` is the first check of every event: with no session it is one boolean,
  with a session it asks the logger and the clock. `ask` is read-only; `Ticket.commit` counts at
  hand-over with a compare-and-set, so a value never goes over 1,000 and a line `DEBUG` leaves empty
  is not counted.
- **The mark.** The `client_id` of a start is stored in the same bounded entry of `BusinessKeys` as
  the key (`Held{key, client}`), by Mule event id, and found through the ancestors of an event id
  (`FlowStarts.parent`), so an eviction drops both and a flow reached by reference or an `async`
  block finds it. A mark-only entry is closed by the end of its execution like a key.
- **The extra line.** `LogEvent.extra` builds it from the inputs of the original, at `DEBUG`, with
  the application attributes still gated by the original's severity, and returns null when
  `DebugSession.line` says there is nothing to add (original at `DEBUG` or `TRACE`, or no field
  added: a payload, a header, `url.query` or a stack trace). It takes, records and releases nothing:
  the duration is read, the summary is not built and no start is closed.
- **Held starts.** An automatic start the connector holds has its extra line built when the start
  is handled (before the flow reads the stream) and kept in the start's `Runnable`; `emitHeld` asks
  the gate and the cap again when the start is written, and drops it if the session ended or the
  category lost `DEBUG`. A start replaced by a hand-written one drops its extra line with it.
- **Calls.** `AutomaticCalls` hands `OutboundCall` a `Probe` (`Probe.OFF` only when no session is on; otherwise a live probe, whose gate and match are asked per event and which the call checks again before it reads anything). The payload
  of an automatic `client.start` is read only when the sending parameter is written as the literal
  `#[payload]` in the component's own XML (`FlowModel.written`: the annotation of the runtime holds
  the defaults, and a body left out would read as the payload); a `client.end` payload only for a
  `tenavu.connector` that is present and not `db`, never on a failed call, and never when the output
  is the object the call took (`target`).
- **Failures.** Matching and writing catch what they can and warn with the class only; a value of
  a property is never in a message.

## The settings: the element and the properties

The settings of an application come from the properties (`tenavu.*`) and, when it has one, from the
global element `tenavu-logger:config` (`internal/TenavuLoggerConfig`, optional, seven fields; each
field has the property of the same meaning). `Shared.load` checks and loads them as one `Shared.Loaded`:

- The data policy and every value the properties give are loaded and checked at deployment, as
  before. A wrong property fails the deployment.
- The runtime builds an extension's configuration after the extension's own objects, so at
  `initialise` the element's values are not there (measured on Mule CE 4.9.0: the configuration
  provider is absent then and present at the first event; the component locator lists the element
  but gives no parameters). With an element in the application, `Loaded` reads its values once, at
  its first use, through the extension manager, and puts them in front of the properties
  (`Shared.overlay`). Without one, everything is final at deployment.
- A value the element and a property both give, and that differs, or a missing environment, makes
  `Loaded.usable()` false: one warning, no event, and no flow raises an error (`log` returns, `log-json`
  returns nothing, the scope runs its chain). Operations, the scope and the automatic events read
  the element the same way, so there is one place for the final values.

## Module map

`src/main/java/com/tenavu/logger/`:

| File | What it does |
|---|---|
| `TenavuLoggerExtension` | the public names |
| `TraceFunctions` | the two DataWeave functions that give the business key of a call |
| `BusinessKey` | the key's value rule, how an expression's value is read, the data policy check and what may be sent |
| `BusinessKeys` | the two bounded maps of keys by Mule event id: executions in progress and the last ended ones; the `client_id` mark of the debug session sits in the same entries |
| `DebugLines` | what `log` and `log-json` ask of the session: the client mark at a `server.start` and the extra line of an event, each behind the gate; the key is looked up only for business keys, or after a match |
| `DebugSession` | the properties of a debug session and their limits, the gate, the matching, the cap of lines for each value, and the write to `tenavu.logger.debug` |
| `LogOperations` | `log`, `log-json` and the `log-request` scope, initialisation, once-only warnings; the parameters with default expressions |
| `TracePoints`, `TracePointFields` | the nine trace points; what each fills from the references it is given (the fields, the outcome and its category, DEBUG extras); which business key an event has |
| `ContextReader` | reads the attributes of other connectors by getter name, the `Method` cached per class |
| `Triggers` | `tenavu.trigger` and `messaging.system.name` from the XML name of a flow's source |
| `Preparation` | one made-up execution at the deployment, built with state of its own and not written, so that the first event finds its classes loaded |
| `FlowStarts` | the bounded map of starts by Mule event id, for the duration of a flow, and beside each the record of its summary, with the bound across executions |
| `Summary` | the record of one execution and its limits; `tenavu.summary` from it and the end's error, or the last one logged; the order of the drops for size |
| `Problem`, `UpstreamBody` | the `problem` of an `error` event (its fields and severity) and the called system's error body |
| `HandlerFlow` | `tenavu.flow.name` in an error handler declared outside any flow |
| `Shared` | what the operations and the automatic events share: the loaded properties and policy, the loggers, the bounded maps |
| `AutomaticRegistration` | the object of `registry-bootstrap.properties`: reads the switches, registers the listeners, is the interceptor factory |
| `Automatic`, `AutomaticEvents` | the `tenavu.trace.*` properties; the contract's table of call operations and the kind of a flow's events |
| `AutomaticFlows`, `Executions`, `FlowModel` | the flow events; the bounded map of traced executions and their held starts; which flows can log a start or route, and what the XML of a call writes |
| `AutomaticCalls`, `Completions` | the call events, around the operation; what runs when its result arrives |
| `OutboundCall` | one execution of the scope: its events, the time and the error type |
| `CallFields`, `Wrapped`, `Targets` | what the scope fills (connector, location, the fields per connector, from the result or the error) and the finding of the operation it wraps, once per scope |
| `AttributesRule` | whether the attributes after a call are the call's own, from the operation's declared type in the extension model (ADR 9) |
| `LogEvent` | builds the event: key checks, one masking pass, schema rules, size; its fields and JSON |
| `ContentReader` | reads `content` and `payload` by media type; leaves streams as they were |
| `Settings` | the properties `tenavu.log.headers`, `tenavu.api.layer`, `tenavu.business_key.adopt`, `tenavu.summary.enabled` and the debug session's |
| `Categories` | the logger of an event, by trace point, connector or `loggerCategory`; each looked up once |
| `EventWriter` | writes the event's JSON line; never touches the thread context |
| `Policies` | one loaded policy per application; the names of the hash key |
| `TraceContext` | `trace_id` and `span_id`, from the `traceparent` that the runtime gives |
| `Severity`, `Warnings` | levels; where warnings go |

`src/main/java/com/tenavu/logger/internal/policy/`:

| File | What it does |
|---|---|
| `DataPolicy`, `Section`, `Masked`, `PolicyException` | what the connector's own package calls; internal, not an API of the connector |
| `PolicyLoader`, `PolicyFile` | reads the layers, validates each file by hand, merges them |
| `Rules` | the immutable result of loading |
| `Masking` | one call: walks the tree, applies rules, modes and paths; top-level attributes |
| `TextMasker` | detectors inside one string, overlaps, actions, `hash` |
| `CoreDetectors`, `Detector`, `PanScanner`, `Checksums` | the contract's detectors |
| `Names`, `PathPattern`, `JsonInput` | field names, policy paths, JSON reading |
| `Repetitions` | rejects a shipped pattern that repeats a group without bound |
| `Warn` | a warning that never throws |

`src/main/resources/com/tenavu/logger/packs/uk.yaml` is the shipped pack.

## The contract

`src/test/resources/contract/` has copies of the contract's schemas and vectors, and the shipped `uk` pack is a copy
too, from the commit in the file `commit`. The tests run against these copies and do not fetch the contract.

A merge in the contract changes nothing here until the commit moves, in a pull request of this repository:

1. Put the new commit in `src/test/resources/contract/commit`. It must be on the contract's `main`: the CI refuses
   another one. This page and [Testing](testing.md) name the commit too.
2. Run `scripts/contract-files.sh update <folder of tenavu-contract>`. Do not edit the copies by hand.
3. Read what changed in the contract's `docs/contract.md` between the two commits: sections 1 and 2, and what it
   takes from section 3 ("In the log" and the composite responses).
4. If a rule changed, change the code, with its test and the spec in `openspec/`.
5. Run `mvn clean verify` and `openspec validate --all --strict`.

**A green build is not enough.** It does not show a rule that changed only in the text, a new file in
`vectors/trace-points/` (it is copied, and needs a test that reads it), or a new file in `vectors/errors/` (add it to
`scripts/contract-files.sh` first).

**The original of the masking is here.** tenavu-errors and tenavu-audit have copies of some classes of
`internal/policy/` (the detectors and the field names), in their `internal/mask/`. A rule changes in the contract first; a
fix of the code has to be taken to both.

**It reads what tenavu-errors leaves.** An automatic end takes the status of a flow that failed from the variable
`tenavuErrorStatus`, in `AutomaticFlows`.

The version that each event carries, `tenavu.contract.version`, is written in `LogEvent`.

## Tests

| Level | Where | Shows |
|---|---|---|
| unit (JUnit) | `src/test/java` | the engine, the contract's vectors (masking, packs, trace points, automatic events, the summary and its size order), the summary's record and bounds, the event, the context reader, the start map, the writer; of the automatic events, what a runtime cannot set up (failures to write, the bounded maps) |
| MUnit | `src/test/munit` | the operations in a runtime: media types, streams, targets, the log, the trace points over a real HTTP listener, the scope with HTTP, File, VM, and the fields per connector with SOAP (a listener of the suite), DB on H2, JMS on ActiveMQ `vm://` and SFTP on Apache MINA SSHD; the logger of each event and levels per child; the business trail (the key across the flow's blocks, HTTP and JMS between two flows, the functions). MUnit deploys every suite as one application, whose layer is `process` (a system property in the pom) |
| integration (failsafe) | `*IT` | the names in the XML schema; every written line against the event schema |
| benchmark (profile `bench`) | `src/bench` | JMH per event and MUnit loops of 10,000 flows; not in the build or in CI ([performance](performance.md)) |

Whole-application tests (automatic events, a company jar, the debug session, failed deployments) are
not here: they are in [`tenavu/tenavu-tests`](https://github.com/tenavu/tenavu-tests)
(`src/it/tenavu-logger`), run on demand.

## Sources of truth and limits

- Behaviour: the [contract](https://github.com/tenavu/tenavu-contract/blob/4fd5729/docs/contract.md)
  sections 1 and 2, what it takes from section 3, and `openspec/`. The `uk` pack, the schemas and the masking, pack, trace point,
  call and composite response vectors are copied at a pinned commit (`4fd5729`); the vectors run in the tests.
- One loaded policy is immutable and shared; per-call state lives in `Masking` and `LogEvent`. The
  start map of `FlowStarts` and the key maps of `BusinessKeys` are the shared mutable state: statics
  of the operations class, so one of each for each application (ADR 6), their methods synchronized.
  The loggers of `Categories` are a third, in a concurrent map.
  The keys have a map of their own so that the end of a flow does not forget them, and a second one
  for ended executions so that those never push out one in progress
  ([limits](performance.md#business-keys-held)).
- At DEBUG a real stack trace often passes the 7168-byte limit of an event and is dropped, with
  `tenavu.truncated`, after `tenavu.payload` and `tenavu.content` (contract section 1, "Size"; the
  [Limits](limits.md) says so for users). The size is measured on the JSON line.
- Company files are read through an internal runtime API (ADR 1), and so is the declared
  attributes type of a wrapped operation (ADR 9).
- The automatic events depend on a registration MuleSoft does not document and, to know which flows
  can log a start, on an internal annotation of the components (ADR 10).
- Limits: [Limits](limits.md) and
  [what the floor does not cover](limits.md#what-the-floor-does-not-cover).

## Decisions

- [ADR 1](adr/0001-policy-on-the-classpath.md): the policy is a file on the classpath, read through the application's class loader.
- [ADR 2](adr/0002-synchronous-masking.md): masking runs in the caller's thread, with a cheap pre-check.
- [ADR 3](adr/0003-shipped-packs-cannot-be-replaced.md): a shipped pack cannot be replaced.
- [ADR 4](adr/0004-two-operations.md): two operations, `log` and `log-json`.
- [ADR 5](adr/0005-scope-around-outbound-calls.md): the scope around outbound calls.
- [ADR 6](adr/0006-context-from-default-parameters.md): the trace point context comes from parameters with default expressions, and the start of a flow from a static map.
- [ADR 9](adr/0009-declared-attributes-type.md): the attributes after a call are read as the operation's declared type allows, from the runtime's extension model.
- [ADR 7](adr/0007-renderings-and-the-mdc.md): the renderings, and the fields in the MDC; superseded by ADR 8.
- [ADR 8](adr/0008-json-only.md): one JSON line, and nothing in the thread context.
- [ADR 10](adr/0010-automatic-events.md): automatic events, registered by `registry-bootstrap.properties`.
- [ADR 11](adr/0011-error-of-a-scope-in-a-shared-handler.md): the error of a scope in a shared error handler is handed to it by the processor interceptor.
