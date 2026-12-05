# ADR 8: One JSON line, and nothing in the thread context

## Status

Accepted (2026-12-05), with the change `json-only-and-process-stage`. Supersedes
[ADR 7](0007-renderings-and-the-mdc.md).

## Context

ADR 7 gave two renderings, `json` and `text`, chosen by `tenavu.log.format`, and the `text` rendering
put every field of the event in the log4j2 thread context (MDC) while it wrote the line. On CloudHub
2.0 (2026-12-04, the payments example of `tenavu-examples`, Mule 4.9.17) the platform ignores the
application's pattern and appends the thread context to every line: the `text` line nearly doubled
and `tenavu.content` reached the INFO line through the thread context. `json` was also the cheaper
rendering in [performance](../performance.md) (about 6.3 against 7.0 us per event at INFO). The
contract now has one rendering and forbids writing event fields to the thread context
([tenavu-contract#15](https://github.com/tenavu/tenavu-contract/pull/15), section 1, "One line of
JSON").

## Decision

`EventWriter` writes the event's JSON, built, masked and limited once as before, to `tenavu.logger`
at the event's level, and never puts, changes or removes a thread context entry: Mule's own
`correlationId` stays as the runtime put it. `TextRenderer` and the property `tenavu.log.format` are
gone; `log-to-target` returns the same JSON. The process stage is normalised in `LogEvent`, after
masking and before the schema check, so `log`, `log-to-target` and `log-request` share it.

Rejected: keeping `text` as an option (its MDC is what CloudHub 2.0 repeats, and without the MDC a
log pipeline would have to parse a line made for people), and a log4j2 layout that pretty-prints
(the application's `log4j2.xml` would have to change; a person pretty-prints a copied line).

## Consequences

- One rendering to test; the contract's rendering vectors and the `text` application are gone.
- A person reads a line by pretty-printing it; a collector parses the line (the OTLP Body on Mule
  4.11 and later).
- Nothing per thread is touched when an event is written, so an appender that fails leaves nothing
  to restore.

## Links

[The spec](../../openspec/specs/event-rendering/spec.md) and the
[contract](https://github.com/tenavu/tenavu-contract/pull/15).
