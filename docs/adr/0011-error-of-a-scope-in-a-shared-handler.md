# ADR 11: The error of a scope in a shared error handler is read from the runtime's chain executor

## Status

Accepted (2026-12-07), with the change `take-the-error-problem` (SW-367).

## Context

In a global `error-handler` or `on-error` the root container of a component is the handler's name, so
`tenavu.flow.name` is that of the flow of the error's failing component (contract section 1). `log`
and `log-json` have the `error` parameter and the interceptor of the automatic calls has the event.
The scope `log-request` has neither: the SDK gives a scope no event, and its public names are fixed
without an `error` parameter. On CE 4.9.0 the `Chain` a scope receives is the runtime's
`ImmutableProcessorChildContextChainExecutor`, which holds that event in the field `originalEvent`.

## Decision

Only for a scope in such a handler, `HandlerFlow.errorOf` reads a field named `originalEvent` from
the chain by reflection and takes the error of that `Event` (a public type). When there is no such
field or it cannot be read, the events have no `tenavu.flow.name`, with a warning; never the
handler's name.

Rejected: an `error` parameter on the scope (a new public name for a value the application never
has to choose); a listener of error handler notifications kept on in every application (tracking
every execution for a rare placement); leaving the field out for every scope in a handler.

## Consequences

- Each new runtime version needs the field checked: the MUnit test "Calls in a handler" of
  `src/test/munit/error-problem-suite.xml` fails when it stops working.

## Links

[The design](../../openspec/changes/take-the-error-problem/design.md) and
[ADR 9](0009-declared-attributes-type.md).
