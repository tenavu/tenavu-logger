# Architecture

One Maven module, `com.tenavu:tenavu-logger-connector`, packaged as a Mule extension (Java SDK,
minimum runtime 4.9, Java 17). It holds the operations, the scope around outbound calls and the
data policy engine, which has no Mule types.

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
  connector -- "one masked JSON line" --> logs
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

On each call:

```mermaid
sequenceDiagram
  participant F as Flow
  participant O as LogOperations
  participant E as LogEvent
  participant C as ContentReader
  participant D as DataPolicy
  participant L as logger tenavu.logger
  F->>O: log(message, content, ...)
  O->>O: level enabled? (log stops here if not)
  O->>E: line(context, level, fields)
  E->>D: maskAttributes(body, flow name, fields, attributes)
  E->>C: read(content), read(payload)
  C->>D: maskJson or mask
  E-->>O: one line, at most 7168 bytes if it can be
  O->>L: write at level
```

Around an outbound call:

```mermaid
sequenceDiagram
  participant F as Flow
  participant O as LogOperations
  participant C as OutboundCall
  participant Ch as Chain (the call)
  participant L as logger tenavu.logger
  F->>O: log-request(parameters, processors)
  O->>C: run(chain, callback)
  C->>L: BEFORE_REQUEST
  C->>Ch: process()
  alt success
    Ch-->>C: result
    C->>L: AFTER_REQUEST, duration
    C-->>F: the result
  else error
    Ch-->>C: error
    C->>L: AFTER_REQUEST at ERROR, duration, error.type
    C-->>F: the same error
  end
```

## Module map

`src/main/java/com/tenavu/logger/`:

| File | What it does |
|---|---|
| `TenavuLoggerExtension` | the public names |
| `LogOperations` | `log`, `log-to-target` and the `log-request` scope, initialisation, once-only warnings |
| `OutboundCall` | one execution of the scope: its two events, the time and the error type |
| `LogEvent` | builds the event: key checks, one masking pass, schema rules, size, JSON |
| `ContentReader` | reads `content` and `payload` by media type; leaves streams as they were |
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
| unit (JUnit) | `src/test/java` | the engine, the contract's vectors, the event |
| MUnit | `src/test/munit` | the operations in a runtime: media types, streams, targets, the log |
| integration (failsafe) | `*IT` | the names in the XML schema; every written line against the event schema |
| applications (invoker) | `src/it` | a company jar, failed deployments, a keyed hash |

## Sources of truth and limits

- Behaviour: the [contract](https://github.com/tenavu/tenavu-contract/blob/b48fa1c/docs/contract.md)
  sections 1 and 2 and `openspec/`. The `uk` pack, the schemas and the masking and pack vectors are
  copied at a pinned commit; the vectors run in the tests.
- One loaded policy is immutable and shared; per-call state lives in `Masking` and `LogEvent`.
- Company files are read through an internal runtime API (ADR 1).
- Limits: [README](../README.md#limits) and
  [what the floor does not cover](../README.md#what-the-floor-does-not-cover).

## Decisions

- [ADR 1](adr/0001-policy-on-the-classpath.md): the policy is a file on the classpath, read through the application's class loader.
- [ADR 2](adr/0002-synchronous-masking.md): masking runs in the caller's thread, with a cheap pre-check.
- [ADR 3](adr/0003-shipped-packs-cannot-be-replaced.md): a shipped pack cannot be replaced.
- [ADR 4](adr/0004-two-operations.md): two operations, `log` and `log-to-target`.
- [ADR 5](adr/0005-scope-around-outbound-calls.md): the scope around outbound calls.
