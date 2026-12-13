# ADR 11: The error of a scope in a shared error handler is handed to it by the interceptor

## Status

Accepted (2026-12-07), with the change `take-the-error-problem` (SW-367).

## Context

In a global `error-handler` or `on-error` the root container of a component is the handler's name, so
`tenavu.flow.name` is that of the flow of the error's failing component (contract section 1). `log`
and `log-json` have the `error` parameter and the interceptor of the automatic calls has the event.
The scope `log-request` has neither: the SDK gives a scope no event, and its public names are fixed
without an `error` parameter.

## Decision

The processor interceptor of [ADR 10](0010-automatic-events.md) also intercepts every
`log-request` written in such a handler, with the automatic events on or off. It holds the error of
the intercepted event under the event's id while the scope runs, and releases it when the scope's
future completes or when starting it throws. Public API only. When no error was handed, the events
have no `tenavu.flow.name`, with a warning; never the handler's name.

Rejected: reading the field `originalEvent` of the runtime's chain executor by reflection (internal
API, to check on each runtime version); an `error` parameter on the scope (a new public name for a
value the application never has to choose); a listener of error handler notifications kept on in
every application (tracking every execution for a rare placement); leaving the field out for every
scope in a handler.

## Consequences

- An application with both automatic switches off has these scopes intercepted, and no other
  processor.
- The MUnit test "Calls in a handler" of `src/test/munit/error-problem-suite.xml`, which runs with
  the switches off, fails when the hand-off stops working.

## Links

[The design](../../openspec/changes/archive/2026-12-07-take-the-error-problem/design.md).
