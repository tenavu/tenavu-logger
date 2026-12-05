# Tasks

## 1. Contract

- [ ] 1.1 tenavu-contract#15 merged. Verify: its `scripts/check.py` and CI on `main`.
- [ ] 1.2 Move the pin to that commit; `scripts/contract-files.sh` stops knowing and copying `vectors/rendering`, and the copied `vectors/rendering/text.json` goes. Verify: `scripts/contract-files.sh check <tenavu-contract>`; `SchemaIT` and `EmittedLineIT` run against the new schema, which passes only once 3.1 normalises the stage (the new pattern rejects `as-it-was-before`).

## 2. One JSON line

- [ ] 2.1 `EventWriter` writes the JSON only and never touches the MDC; `Settings` keeps `tenavu.log.headers` only; `TextRenderer`, `TextRendererTest` and `TextRenderingVectorsTest` are deleted. "Runtime's entries", "Pattern with the thread context", "Appender fails": a new `EventWriterTest` (unit, `RecordingLogger` records the thread context the appender sees); "Leftover property": `PropertiesTest` (unit) and the application `src/it/header-list` (2.3).
- [ ] 2.2 "Large content", "Large message": `log-content-test-suite.xml` (MUnit, existing); "Application log configuration", "Line breaks", "Nothing read when disabled": `log-operation-test-suite.xml` (MUnit, existing; "Line breaks" loses its `text` half).
- [ ] 2.3 The application `src/it/fail-log-format` goes; `src/it/text-rendering` becomes `src/it/header-list`, holding only "Own list" (trace-point-context), with no `%X` pattern; it keeps `tenavu.log.format=text` in its properties, so its deployment also proves "Leftover property", and its `verify.groovy` counts one test. Verify: `mvn clean verify` runs the invoker applications.

## 3. Process stage

- [ ] 3.1 Normalise `tenavu.process.stage` in `LogEvent.accept`, after masking and before the schema check. "Upper case", "Masked stage", "Nothing left", and "All set" / "Rejected values" still passing: `LogEventTest` (unit); "Scope": `OutboundCallTest` (unit); the contract's `process_stage` vectors: `TracePointVectorsTest` (unit, the rule added to its list, calling the normaliser directly because the inputs are already after the data policy); "Caller's fields" (outbound-request-logging): `log-request-test-suite.xml` (MUnit), expecting `as_it_was_before`.

## 4. Benchmark

- [ ] 4.1 `EventBenchmark` keeps its `json` cases; the `text` cases and `src/bench/loop-text` go; `src/bench/loop-json` drops `tenavu.log.format` from its properties, from the labels its suite prints and from its pom comment. Verify: `mvn -Pbench test-compile` compiles; the figures in `docs/performance.md` for `json` stay as measured on 2026-12-04 (no rerun: the `json` path does not change).

## 5. Documentation and checks

- [ ] 5.1 README (renderings section, properties table, the `processStage` row, `log-to-target`, the build paragraph on `src/it`, the pinned contract commit and the copied vectors, not verified), `docs/architecture.md`, `docs/performance.md`, ADR 7 marked superseded, new ADR 8; after the archive, the Purpose of `openspec/specs/event-rendering/spec.md` rewritten (a delta cannot change it) as one line of JSON, contract §1 "One line of JSON", the thread context untouched. Verify: `grep -rniE "tenavu.log.format|text rendering|\`text\`|loop-text|MDC|TextRenderer" README.md docs src openspec/specs` finds only ADR 7, ADR 8, `src/it/header-list`'s leftover property and the rule against the MDC.
- [ ] 5.2 `mvn clean verify` (Java 17, Mule CE settings) and `openspec validate --all --strict`.
