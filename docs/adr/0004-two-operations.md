# ADR 4: Two operations, log and log-to-target

## Status

Accepted (2026-12-03), with the change `add-log-operation`. Since `connector-ergonomics`
(2026-12-07) the second operation is named `log-json`; the decision is unchanged.

## Context

A Mule developer wants to write an event, and sometimes to keep it (to send it on). An operation
that returns a value replaces the payload when it has no `target`, and a void operation has no
`target` at all (measured on 4.9).

## Decision

`tenavu-logger:log` returns nothing. `tenavu-logger:log-to-target` writes the same event and returns it
as `application/json`. Rejected: one operation that returns the event, because every use without
`target` would silently replace the payload.

## Consequences

- The common call cannot change the Mule message.
- `log-to-target` without `target` replaces the payload, as any Mule operation does.
- `log` does no work at a disabled level; `log-to-target` always builds the event.
- The two share their parameters and must stay in step; `SchemaIT` checks both.
- The [contract](https://github.com/tenavu/tenavu-contract/blob/b48fa1c/docs/contract.md) section 1
  states that the same object goes to log4j2 and to `target`.
