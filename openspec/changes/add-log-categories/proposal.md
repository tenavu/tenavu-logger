# Proposal

## Why

CloudHub and log4j2 set levels per logger, and every event goes to the one logger `tenavu.logger`, so DEBUG is all or nothing (SW-334). `tenavu.logger.client.http` at DEBUG would show a call's headers and payload masked, which Mule's HTTP wire log shows raw.

"Contract" means `tenavu/tenavu-contract` section 1 "Categories", changed for SW-334 (it replaces "two fixed loggers").

## What Changes

- Each event goes to a child of `tenavu.logger` derived from its trace point and, for a call, its connector.
- `log`, `log-to-target` and `log-request` gain `loggerCategory`, a fixed text or `${property}` (no expression), which replaces the derived suffix.
- The level of an event's own logger decides whether it is written and whether DEBUG extras are read.

## Capabilities

### New Capabilities

- `log-categories`

### Modified Capabilities

- `log-operation` ("Public names", "Writing the event"), `outbound-request-logging` ("Parameters of the scope"), `event-rendering` (the logger of the line).

## Impact

`LogOperations`, `OutboundCall` (the level check per category), a small class for the logger of an event, MUnit and unit tests, README (log4j2 configuration, the CloudHub 2.0 additivity note), `docs/architecture.md`, the contract pin. No new dependency. A `log4j2.xml` that names `tenavu.logger` keeps working; a pattern with `%c` shows the child's name.

## Out of scope

- Categories for `tenavu.audit`; a category as an event field; a hierarchy by flow; setting levels from an application property.

## Implicit requirements

- Errors and invalid input: an invalid category is ignored with a warning; logging never fails the flow.
- Limits: 64 characters; the names come from the configuration, so their number is bounded by it.
- Repetition and idempotency: n/a: no state beyond the loggers used.
- Concurrency: the extension keeps the loggers it used in a concurrent map, so that no event pays a lookup in the logging framework.
- Security: log patterns write the logger name unmasked, so the name never comes from an expression, and its characters are restricted.
- Logs and observability: this is the product.

## Open questions for G1

1. Hierarchy by kind and connector, as in the card. Alternatives: by flow (`tenavu.logger.<flow>`; flow names hold `:` and `\`, and one flow mixes kinds) or a field in the event (does not set levels). Recommended: by kind.
2. A call's category uses the connector (`client.http`), not the called system's name (`peer`). Recommended: connector; `loggerCategory` covers the other need.
3. Events with no trace point stay on `tenavu.logger`. Recommended: yes.
4. The parameter is `loggerCategory` (the card said `category`, which would be confused with `outcomeCategory`) and takes no expression. Recommended: yes; accepting expressions later is compatible, removing them is not.

## Documentation

`README.md`, `docs/architecture.md`. After merge: vault `10-personal/projects/mulesoft/tenavu/_index.md` and `reference/contrato.md`.
