# Architecture

One Maven module, `com.tenavu:tenavu-logger-connector`, packaged as a Mule extension (Java SDK,
minimum runtime 4.9, Java 17). It holds the operations, the scope around outbound calls, the trace
point context (what each trace point fills from the Mule event), the JSON line and the data policy
engine, which has no Mule types.

## Context

```mermaid
flowchart LR
  app["Mule application<br/>flows, tenavu/*.yaml, properties"]
  connector["tenavu-logger<br/>operations, scope and data policy engine"]
  company["Company jar<br/>policies and packs"]
  contract["tenavu-contract<br/>schemas, vectors, uk pack"]
  logs["Application's log4j2<br/>logger tenavu.logger"]
  app -- "log, log-to-target, log-request" --> connector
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
  participant T as TracePointFields
  participant E as LogEvent
  participant C as ContentReader
  participant D as DataPolicy
  participant W as EventWriter
  participant L as logger tenavu.logger
  F->>O: log(tracePoint, message, ...) with messageAttributes, error, status, payload
  O->>S: start or end of the flow (before the level check)
  O->>O: level enabled? (log stops here if not)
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
  participant L as logger tenavu.logger
  F->>O: log-request(parameters, processors)
  O->>O: the wrapped operation (once per scope)
  O->>C: run(chain, callback)
  C->>L: client.start
  C->>Ch: process()
  alt success
    Ch-->>C: result
    C->>L: client.end, duration, response fields of an http call
    C-->>F: the result
  else error
    Ch-->>C: error
    C->>L: client.end at ERROR, duration, error.type
    C-->>F: the same error (a connection failure: a new one with the same type)
  end
```

A connection failure is the one error the scope does not hand on as it is: Mule would type it as
the scope's own `TENAVU-LOGGER:CONNECTIVITY`, so `OutboundCall.passedOn` raises one connection
exception with the type the call raised (SW-336).

A scope that wraps a messaging `publish` writes one `producer.send` in place of the pair.

## Module map

`src/main/java/com/tenavu/logger/`:

| File | What it does |
|---|---|
| `TenavuLoggerExtension` | the public names |
| `LogOperations` | `log`, `log-to-target` and the `log-request` scope, initialisation, once-only warnings; the parameters with default expressions |
| `TracePoints`, `TracePointFields` | the nine trace points; what each fills from the references it is given (the fields, the outcome, DEBUG extras) |
| `ContextReader` | reads the attributes of other connectors by getter name, the `Method` cached per class |
| `Triggers` | `tenavu.trigger` and `messaging.system.name` from the XML name of a flow's source |
| `FlowStarts` | the bounded map of starts by Mule event id, for the duration of a flow |
| `OutboundCall` | one execution of the scope: its events, the time and the error type |
| `CallFields`, `Wrapped` | what the scope fills (connector, location, response fields) and the finding of the operation it wraps |
| `LogEvent` | builds the event: key checks, one masking pass, schema rules, size; its fields and JSON |
| `ContentReader` | reads `content` and `payload` by media type; leaves streams as they were |
| `Settings` | the property `tenavu.log.headers` |
| `EventWriter` | writes the event's JSON line; never touches the thread context |
| `Policies` | one loaded policy per application; the names of the hash key |
| `Severity`, `Warnings` | levels; where warnings go |

`src/main/java/com/tenavu/logger/policy/`:

| File | What it does |
|---|---|
| `DataPolicy`, `Section`, `Masked`, `PolicyException` | the public API |
| `PolicyLoader`, `PolicyFile` | reads the layers, validates each file by hand, merges them |
| `Rules` | the immutable result of loading |
| `Masking` | one call: walks the tree, applies rules, modes and paths; top-level attributes |
| `TextMasker` | detectors inside one string, overlaps, actions, `hash` |
| `CoreDetectors`, `Detector`, `PanScanner`, `Checksums` | the contract's detectors |
| `Names`, `PathPattern`, `JsonInput` | field names, policy paths, JSON reading |
| `Repetitions` | rejects a shipped pattern that repeats a group without bound |

`src/main/resources/com/tenavu/logger/packs/uk.yaml` is the shipped pack.

## Tests

| Level | Where | Shows |
|---|---|---|
| unit (JUnit) | `src/test/java` | the engine, the contract's vectors (masking, packs, trace points), the event, the context reader, the start map, the writer |
| MUnit | `src/test/munit` | the operations in a runtime: media types, streams, targets, the log, the trace points over a real HTTP listener, the scope with HTTP, File and VM |
| integration (failsafe) | `*IT` | the names in the XML schema; every written line against the event schema |
| applications (invoker) | `src/it` | a company jar, failed deployments, a keyed hash, an own header list, the bodies at DEBUG |
| benchmark (profile `bench`) | `src/bench` | JMH per event and MUnit loops of 10,000 flows; not in the build or in CI ([performance](performance.md)) |

## Sources of truth and limits

- Behaviour: the [contract](https://github.com/tenavu/tenavu-contract/blob/1a4ea41/docs/contract.md)
  sections 1 and 2 and `openspec/`. The `uk` pack, the schemas and the masking, pack and trace point
  vectors are copied at a pinned commit (`1a4ea41`); the vectors run in the tests.
- One loaded policy is immutable and shared; per-call state lives in `Masking` and `LogEvent`. The
  start map of `FlowStarts` is the one shared mutable state: a static of the operations class, so
  one for each application (ADR 6).
- At DEBUG a real stack trace often passes the 7168-byte limit of an event and is dropped, with
  `tenavu.truncated`, after `tenavu.payload` and `tenavu.content` (contract section 1, "Size"; the
  [README](../README.md#limits) says so for users). The size is measured on the JSON line.
- Company files are read through an internal runtime API (ADR 1).
- Limits: [README](../README.md#limits) and
  [what the floor does not cover](../README.md#what-the-floor-does-not-cover).

## Decisions

- [ADR 1](adr/0001-policy-on-the-classpath.md): the policy is a file on the classpath, read through the application's class loader.
- [ADR 2](adr/0002-synchronous-masking.md): masking runs in the caller's thread, with a cheap pre-check.
- [ADR 3](adr/0003-shipped-packs-cannot-be-replaced.md): a shipped pack cannot be replaced.
- [ADR 4](adr/0004-two-operations.md): two operations, `log` and `log-to-target`.
- [ADR 5](adr/0005-scope-around-outbound-calls.md): the scope around outbound calls.
- [ADR 6](adr/0006-context-from-default-parameters.md): the trace point context comes from parameters with default expressions, and the start of a flow from a static map.
- [ADR 7](adr/0007-renderings-and-the-mdc.md): the renderings, and the fields in the MDC; superseded by ADR 8.
- [ADR 8](adr/0008-json-only.md): one JSON line, and nothing in the thread context.
