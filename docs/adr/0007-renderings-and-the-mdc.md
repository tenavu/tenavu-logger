# ADR 7: The renderings are made after the event, and the text rendering fills the MDC

## Status

Superseded (2026-12-05) by [ADR 8](0008-json-only.md). Accepted (2026-12-04), with the change
`trace-points-and-renderings`.

## Context

A person reading a console wants a line they can read, and a log pipeline wants fields. The contract
(section 1, "Renderings") has two renderings chosen by the property `tenavu.log.format`, `json` (the
default) and `text`, and says the `text` rendering also puts the fields in the log4j2 thread context
(MDC), because Mule 4.11 and later exports the message as the Body and every MDC entry as an
attribute of an OTLP log record (measured on CE 4.11.0, in `design.md`). The size limit and the drops
are measured on the JSON.

## Decision

The event is built, masked and limited once, as before. `EventWriter` then turns the final fields
into the `json` line or, with `text`, into the line of `TextRenderer` (pinned by the contract's
`vectors/rendering`), and writes it to `tenavu.logger` at the event's level. In `text` it takes a copy of
the MDC, puts every field of the event in it as text (a nested value or an array as JSON), writes the
line and restores the copy in `finally`, so the entries of Mule's own survive and a later line is
clean. The nested `content` and `payload` lines are built only when `tenavu.logger` is enabled for
DEBUG. `log-to-target` returns the JSON in both. The property is read once at deployment and a
wrong value fails it.

Rejected: a log4j2 layout (the application's `log4j2.xml` would have to change, and `target` would not
get it), and rendering before the size limit (the two renderings would drop different fields).

## Consequences

- A rendering adds no value and never shows what masking removed: it only formats the final fields.
- The MDC is written and restored on every `text` event; the cost is in [performance](../performance.md).
- A failure of an appender is warned about and never reaches the flow; the MDC is restored all the same.
- The property is the application's: all suites of the connector's own build are one application, so
  the `text` rendering was tested in the application `src/it/text-rendering` (since removed).
- An appender that needs the line in JSON must use `tenavu.log.format=json`; the `text` line is for
  people and is never parsed (contract).

## Links

[The spec](../../openspec/specs/event-rendering/spec.md) and the
[contract](https://github.com/tenavu/tenavu-contract/blob/a2b4c14/docs/contract.md).
