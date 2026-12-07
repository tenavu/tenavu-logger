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
