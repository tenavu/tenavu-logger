# Tasks

## 1. Contract

- [ ] 1.1 tenavu-contract#15 merged. Verify: its `scripts/check.py` and CI on `main`.
- [ ] 1.2 Move the pin to that commit; `scripts/contract-files.sh` stops knowing and copying `vectors/rendering`, and the copied `vectors/rendering/text.json` goes. Verify: `scripts/contract-files.sh check <tenavu-contract>`; `SchemaIT` and `EmittedLineIT` run against the new schema.

## 2. One JSON line

- [ ] 2.1 `EventWriter` writes the JSON only and never touches the MDC; `Settings` keeps `tenavu.log.headers` only; `TextRenderer`, `TextRendererTest` and `TextRenderingVectorsTest` are deleted. "Runtime's entries", "Pattern with the thread context", "Appender fails": a new `EventWriterTest` (unit, `RecordingLogger` records the thread context the appender sees); "Leftover property": `PropertiesTest` (unit).
- [ ] 2.2 "Target and line", "Masked value": `log-operation-test-suite.xml` (MUnit), next to "Target".
- [ ] 2.3 "Large content", "Large message": `log-content-test-suite.xml` (MUnit, existing); "Application log configuration", "Line breaks", "Nothing read when disabled": `log-operation-test-suite.xml` (MUnit, existing; "Line breaks" loses its `text` half).
- [ ] 2.4 The application `src/it/fail-log-format` goes; `src/it/text-rendering` becomes `src/it/header-list`, holding only "Own list" (trace-point-context), with no `tenavu.log.format` and no `%X` pattern, and its `verify.groovy` counts one test. Verify: `mvn clean verify` runs the invoker applications.

## 3. Process stage

- [ ] 3.1 Normalise `tenavu.process.stage` in `LogEvent.accept`, after masking. "Upper case", "Masked stage", "Nothing left": `LogEventTest` (unit); "Scope": `OutboundCallTest` (unit); the contract's `process_stage` vectors: `TracePointVectorsTest` (unit, the rule added to its list).

## 4. Benchmark

- [ ] 4.1 `EventBenchmark` keeps its `json` cases; the `text` cases and `src/bench/loop-text` go. Verify: `mvn -Pbench test-compile` compiles; the figures in `docs/performance.md` for `json` stay as measured on 2026-12-04 (no rerun: the `json` path does not change).

## 5. Documentation and checks

- [ ] 5.1 README (renderings section, properties table, `log-to-target`, not verified), `docs/architecture.md`, `docs/performance.md`, ADR 7 marked superseded, new ADR 8. Verify: `grep -rniE "tenavu.log.format|text rendering|MDC|TextRenderer" README.md docs src` finds only ADR 7, ADR 8 and the rule against the MDC.
- [ ] 5.2 `mvn clean verify` (Java 17, Mule CE settings) and `openspec validate --all --strict`.
