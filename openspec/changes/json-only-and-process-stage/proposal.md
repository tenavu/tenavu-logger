# Proposal

## Why

On CloudHub 2.0 (2026-12-04, `payments-app` of `tenavu-examples`, Mule 4.9.17) the platform ignores the application's log4j pattern and appends the MDC to every line: the `text` rendering's line nearly doubled (at most 1871 bytes against 1186 in `json`) and `tenavu.content` reached the INFO line through the MDC. `json` is also the faster rendering (6.3 µs against 7.0 µs per event at INFO; 86 µs against 119 µs at DEBUG with a 4 KB payload), and a person can pretty-print a copied line. Bruno decided that tenavu events are JSON only (SW-329).

"Contract" means `tenavu/tenavu-contract` `docs/contract.md`, `schemas/log-event.schema.json` and `vectors/` as amended by [tenavu-contract#15](https://github.com/tenavu/tenavu-contract/pull/15): section 1 "One line of JSON", "OpenTelemetry in the runtime" and "Process stage"; the `text` rendering, `tenavu.log.format` and the MDC are gone from it.

## What Changes

- **BREAKING** The `text` rendering and the property `tenavu.log.format` are removed: every event is written to `tenavu.logger` as one line of JSON. A `tenavu.log.format` left in an application's properties is an unknown property and is ignored. Nothing is published, so no migration path.
- **BREAKING** The extension no longer writes to the log4j2 thread context (MDC). Entries the runtime puts there (Mule's `correlationId`) are left as they are.
- `processStage` (of `log`, `log-to-target` and `log-request`) is normalised to lowercase snake_case as contract §1 "Process stage" states, after masking: `CARD_AUTHORISATION` becomes `card_authorisation`; a value empty after normalising is left out with a warning.
- The contract pin moves to the merged commit of tenavu-contract#15; the copied `vectors/rendering` is dropped and the new `process_stage` vectors run.
- The benchmark keeps its `json` cases; the `text` cases, the `loop-text` application and their rows in `docs/performance.md` go.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `event-rendering`: one JSON line; no rendering property, text line, nested text lines or MDC.
- `log-operation`: the size limit and the writing requirement lose their `text` wording; `processStage` is normalised.

## Impact

`EventWriter`, `Settings` (keeps `tenavu.log.headers` only), `LogOperations`, `LogEvent` (the stage); `TextRenderer` and its tests are deleted, with the applications `src/it/fail-log-format` and `src/bench/loop-text`; `src/it/text-rendering` keeps only its header-list test, as `src/it/header-list`. `scripts/contract-files.sh` stops copying `vectors/rendering`. README, `docs/architecture.md`, `docs/performance.md`, ADR 7 superseded by a new ADR 8. No dependency changes. `tenavu-examples` already writes `json` only (tenavu-examples#3); it gets a follow-up pull request only if something in it still names `text` or the MDC.

## Out of scope

- The findings of the CloudHub 2.0 run that are not about the rendering (see Open questions).
- The ideas listed on SW-329 (a business key field, W3C trace context across apps and queues, `error.type` without `exception.message`, the outbound body size on `client.start`): each is its own card, SW-330 to SW-334 and SW-326/SW-327.
- An OTLP export by the connector, or a collector configuration.
- Splitting camelCase in the process stage (the contract does not split it).

## Implicit requirements

- Errors and invalid input: a stage that is not a string or is empty after normalising is left out with a warning naming `processStage`, never failing the flow (requirement "Process stage"); an appender that throws is warned about and never reaches the flow, as before ("One JSON line").
- Limits: unchanged; the size limit is measured on the JSON, which is now the only line.
- Repetition and idempotency: normalising is idempotent (a normalised value stays the same), pinned by the contract vector `process-stage-already-snake`.
- Concurrency: removing the MDC writes removes the only per-thread state the writer touched; nothing new.
- Security: normalising runs after masking, so detectors see the original text and a masked value becomes `redacted`; nothing of an event reaches the MDC, which CloudHub 2.0 appends to every line at every level.
- Logs and observability: this is the product; `docs/performance.md` keeps the `json` figures.

## Open questions

1. Which findings of the CloudHub 2.0 run belong in this change, if any? Among them: the dropped `authorization` header, a 4xx decline logged at ERROR, and the `client.end` level for a 4xx. Recommended: none here; each stays on SW-329 or gets its own card, because none is about how the event is written.

## Documentation

`README.md` (renderings section, properties table, the `processStage` row, `log-to-target`, the build paragraph on `src/it`, the pinned contract commit and copied vectors, not verified), the Purpose of `openspec/specs/event-rendering/spec.md` after the archive, `docs/architecture.md` (context diagram, write sequence, classes, tests), `docs/performance.md` (the `text` rows and the `loop-text` column), `docs/adr/0007-renderings-and-the-mdc.md` (superseded) and a new `docs/adr/0008-json-only.md`. After merge, in the brain vault: `10-personal/projects/mulesoft/tenavu/reference/contrato.md` and `_index.md`.
