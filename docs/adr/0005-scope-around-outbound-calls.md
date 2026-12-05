# ADR 5: A scope around outbound calls

## Status

Accepted (2026-12-03), with the change `add-outbound-scope`.

## Context

Logging an outbound call by hand takes a logger before it, one after it and a timer in a
variable, and writes nothing when the call fails. The contract (section 1, "Outbound calls") has
`tenavu.duration_ms` for the end of such a call. On 4.9 a Mule SDK scope gets the processors as a
`Chain`; the error it raises implements the public `MuleException`, and handing that same error to
the callback keeps its type for the flow (measured).

## Decision

`tenavu-logger:log-request` is a method of `LogOperations`, so it shares the properties, the policy
and the warnings; the work of one execution is in `OutboundCall`, plain Java over `Chain`. The
name follows the trace points. A failed call is written at `ERROR`. The parameters are read once,
before the call. Rejected: a class of its own (it would load everything again), separate
parameters for the end event (nothing needed them yet) and `WARN` for a failure.

## Consequences

- The events cannot hold anything of the response: the parameters are evaluated before it exists.
- An error the flow handles later is still an `ERROR` event.
- The `AFTER_REQUEST` event is built and masked in the completion of the call, on whatever
  thread that is: with a non-blocking connector, not necessarily the flow's own (ADR 2 masks in
  the calling thread).
- Mule gives the scope a `target`; with it, variables set inside the scope are lost.
- The runtime's error class is internal; only its public `MuleException` interface is used, and
  MUnit covers it on each runtime tested.
- Amended 2026-12-05 (SW-336): "the same error keeps its type" was measured with `FILE:ILLEGAL_PATH`
  and does not hold for a connection failure. On CE 4.9.0 Mule finds the `ConnectionException` in the
  causes of what the scope raises and types it as the scope's own `TENAVU-LOGGER:CONNECTIVITY`. The
  scope now raises, for a typed error that holds one, a single `ConnectionException` with the type
  the call raised (public `mule-api` only). Its description and failing component stay what Mule
  gave before the fix: the connection's message and the scope.

## Links

[The spec](../../openspec/specs/outbound-request-logging/spec.md) and the
[contract](https://github.com/tenavu/tenavu-contract/blob/b48fa1c/docs/contract.md).
