# ADR 10: Automatic events, registered by registry-bootstrap

## Status

Accepted (2026-12-05), with the change `add-automatic-events`.

## Context

A flow got `server.start`, `server.end` and the call events only where the developer wrote them
(SW-330, SW-324). The family's principle is that the developer declares once and the connector
repeats. An extension has no documented hook that runs in an application with none of its elements.
The spikes of 2026-12-05 showed that a `META-INF/org/mule/runtime/core/config/registry-bootstrap.properties`
in the extension's jar makes the runtime build an object that gets the configuration properties, the
component locator, the Mule context and the notification registry injected, and that can be a
processor interceptor factory (Mule CE 4.9.0 and 4.11.0 locally, CloudHub 2.0 with 4.9.24 and
4.13.2). The build of this change checked that the object loads the data policy, a company's
included, and shares the in-memory state of the operations.

## Decision

- **Registration:** one object, `AutomaticRegistration`, named in `registry-bootstrap.properties`.
  It owns the listeners and is the `ProcessorInterceptorFactory`. With both switches off it does
  nothing, except the interception [ADR 11](0011-error-of-a-scope-in-a-shared-handler.md) added. Rejected: a global `<tenavu-logger:config/>`, documented, but one line of XML in every
  application, which the card rejects.
- **Flows:** `PipelineMessageNotification` (public `mule-api`). Rejected: a `FlowInterceptor`, for
  its cost (about 12 us per flow in the spike).
- **Calls:** a processor interceptor with `around`, building the events with the scope's
  `OutboundCall`.
- **Written by hand:** the automatic start is held while the execution may still log its own, and
  the decision is taken at run time. Rejected: write it at once and turn the later hand-written
  start into `internal`, which loses the key on the start line and changes the developer's trace
  point.
- **Status of a targeted request:** with a `target` the event after the call still holds the
  earlier message, so the status comes from the HTTP connector's public `REQUEST_COMPLETE`
  extension notification.

## Consequences

- A runtime upgrade may stop loading the registration with no error. The deployment line
  (`automatic events are on`) is the sign; each new runtime version needs the applications of
  `tenavu/tenavu-tests` (`src/it/tenavu-logger`) run on it.
- `FlowModel` reads the parameters of components from an internal annotation. If that changes,
  what cannot be read counts as able to log a start: starts are written later, not twice.
- A held start is lost if the process dies.
- `log-request` is intercepted too when calls are on, only to forget its ids when it ends; the
  application of `tenavu/tenavu-tests` checks that it still hands on the same error.
- A processor interceptor and a listener run on the flow's thread, so their cost is the flow's
  ([performance](../performance.md#automatic-events)). With both switches off there is none, except for a
  `log-request` in a global error handler ([ADR 11](0011-error-of-a-scope-in-a-shared-handler.md)).

## Links

[The change](../../openspec/changes/archive/2026-12-05-add-automatic-events/) and the contract's section 1,
"Automatic events" ([tenavu-contract#19](https://github.com/tenavu/tenavu-contract/pull/19)).
