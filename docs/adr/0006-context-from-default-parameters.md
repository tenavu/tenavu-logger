# ADR 6: The context of a trace point comes from parameters with default expressions, and the start of a flow from a static map

## Status

Accepted (2026-12-04), with the change `trace-points-and-renderings`.

## Context

Each trace point of the contract (section 1, "Trace points") carries its own context, so the
developer writes only the trace point and the message. The SDK gives an operation no access to the
Mule event beyond `CorrelationInfo` (correlation id, event id) and `ComponentLocation`. The attribute
classes of the HTTP, VM and other connectors are not on the extension's class path. An operation
has no timer, and `server.end` needs the duration of the flow that `server.start` began.

## Decision

- `log` and `log-to-target` take optional parameters whose defaults are expressions, `messageAttributes`
  (`#[attributes]`), `error` (`#[error]`), `status` (`#[vars.httpStatus]`) and `payload`
  (`#[payload]`), in the Advanced tab. They hand over references: nothing is read until the trace
  point decides to, and at INFO the payload is never read. They are `Object` (and
  `TypedValue<Object>` for `payload`), so no coercion error reaches the flow. The foreign attribute
  objects are read by getter name, the `Method` cached per class (`ContextReader`); a missing or
  throwing getter leaves the field out. Rejected: one DataWeave default that builds a map (it reads
  every field on every call) and a processor interceptor (a later card, SW-324).
- `server.start` and `consumer.start` put `System.nanoTime()` under `CorrelationInfo.getEventId()` in
  one synchronised, access-ordered map of at most 10,000 entries that drops the eldest and warns on
  the first drop only; `server.end` and `consumer.end` remove the entry and compute the duration.
  Both touch it before the level check, so a disabled end still forgets its start. The map is a
  static of the operations class: the runtime makes one instance of the class for each processor
  (observed on CE 4.9.0), and the extension's class loader is the application's own, so the map is
  one for each application.
- A flow reached by `flow-ref` runs under a child event whose id is the caller's id followed by
  `_<digits>` (observed on CE 4.9.0; an error handler of a flow keeps the flow's id). An end that finds
  no start under its own id looks again without its last `_<digits>`, nearest ancestor first, and takes
  the first start it finds. An id that does not extend a start's id never matches it.
- The source of the flow (`tenavu.trigger`) and the location of a failing or wrapped component come
  from `ConfigurationComponentLocator`, once per flow, scope or failing component and cached. A start written in a flow reached by `flow-ref` is not found by an end in its caller (the lookup goes from child to parent only).

Rejected for the map: a `ConcurrentHashMap` with no bound (an end that never comes leaks), Caffeine
(a new bundled dependency for one map) and decoding the time from the event id (an implementation
detail of Mule).

## Consequences

- The default expressions are evaluated on every call, even when the level is off. They are plain
  references; `#[null]` switches each off ([Operations](https://tenavu.com/docs/logger/operations/#log)).
- A flow reached by `flow-ref` gets the duration of its caller's request. If a later runtime changes
  the id format, such an end has no duration and the field is left out, as for any end without a start.
- An event that never ends holds its entry until 10,000 newer ones push it out; an evicted start gives
  an end with no duration.
- A connector that renames a getter loses that field until `ContextReader` follows; the MUnit suites
  run the real HTTP, File and VM connectors to show it.
- `messaging.destination.name` is filled for the VM listener only: no public API gives it for every
  broker, so each connector follows in its own change, with a test.

## Links

[The spec](../../openspec/specs/trace-point-context/spec.md) and the
[contract](https://github.com/tenavu/tenavu-contract/blob/a2b4c14/docs/contract.md).
