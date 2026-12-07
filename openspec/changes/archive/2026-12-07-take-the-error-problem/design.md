## Context

Contract section 3 "In the log"; spike SW-365 (in a referenced handler the root container is the
handler's name, and `tenavu.component.path` is still right).

## Decisions

- **The problem is one parameter that takes the body** (JSON text or object), not one per member: it
  is what `tenavu-errors:handle` returns, and it cannot get out of step with the answer. Rejected:
  parameters for type, status and causes.
- **`status` stays the source of `http.response.status_code`,** as on `server.end`: the logger cannot
  tell from a private flow whether the execution came over HTTP.
- **The flow name in a referenced handler comes from the failing component:** the first segment of
  its path, when the root container of the writing component is neither a `flow` nor a `sub-flow`.
  Rejected: the flow whose handling runs the handler (an operation cannot know it without tracking
  every execution), and leaving the field out always.

## Risks

To prove first, on CE 4.9.0: the root container and the failing component seen by an operation inside
a global handler and an `on-error ref`; reading `errorMessage` of an HTTP error without consuming
the stream the listener or a later processor needs.

## Probe result (task 1.1, Mule CE 4.9.0, 2026-12-07)

A throwaway MUnit suite with the connector temporarily instrumented.

- **Root container in a handler declared outside any flow** (global `error-handler` by `ref` and as
  `defaultErrorHandler-ref`, `on-error ref`, a `choice` inside one): the handler's name. The first
  part of the writing component's location has type `ERROR_HANDLER` or `ON_ERROR`; that is what the
  connector tests. A sub-flow called from the handler keeps its own name.
- **Failing component:** the path in the failing flow, private flow or sub-flow, so its first segment
  is the name. A default error handler that continues handles the failure of a private flow inside
  that flow, so the caller never sees it.
- **Error of a scope:** `log-request` has no `error` parameter and the SDK gives it no event. The
  chain it receives (`ImmutableProcessorChildContextChainExecutor`) holds it in the field
  `originalEvent`, which only reflection reaches.
- **`errorMessage` of an HTTP error:** with the default streaming it is a `CursorStreamProvider`, read
  with a cursor of our own, and the handler still reads the whole body. With
  `non-repeatable-stream` it is a plain `InputStream`, which is not read.
- **Retry:** `MULE:RETRY_EXHAUSTED` has no message of its own; the retried HTTP error, with its
  message and status, is its suppressed error.
- **Composite:** the error's message is the routing result, with no response attributes, and each
  child holds its own response.

After review, the scope does not read that field: the processor interceptor hands it the error of its
event, through public API, with the automatic events on or off (ADR 11).
