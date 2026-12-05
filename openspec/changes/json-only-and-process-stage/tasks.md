# Tasks

## 1. Contract

- [ ] 1.1 tenavu-contract#15 merged. Verify: its `scripts/check.py` and CI on `main`.
- [ ] 1.2 Move the pin to that commit; `scripts/contract-files.sh` stops knowing and copying `vectors/rendering`, and the copied `vectors/rendering/text.json` goes. Verify: `scripts/contract-files.sh check <tenavu-contract>`; `SchemaIT` and `EmittedLineIT` run against the new schema, which passes only once 3.1 normalises the stage (the new pattern rejects `as-it-was-before`).

## 2. One JSON line

- [ ] 2.1 `EventWriter` writes the JSON only and never touches the MDC, and its callers (`LogOperations` at its three writes) stop passing a format; `Settings` keeps `tenavu.log.headers` only; `TextRenderer`, `TextRendererTest` and `TextRenderingVectorsTest` are deleted; `PropertiesTest` loses its format assertions and the "Wrong value" test and keeps the header ones. "Runtime's entries", "Appender fails": a new `EventWriterTest` (unit, `RecordingLogger` records the thread context the appender sees).
- [ ] 2.2 "Large content", "Large message": `log-content-test-suite.xml` (MUnit, existing); "Application log configuration", "Line breaks", "Nothing read when disabled": `log-operation-test-suite.xml` (MUnit, existing and unchanged).
- [ ] 2.3 The application `src/it/fail-log-format` goes; `src/it/text-rendering` becomes `src/it/header-list`, holding only "Own list" (trace-point-context), with no `tenavu.log.format` and no `%X` pattern, and its `verify.groovy` counts one test. Verify: `mvn clean verify` runs the invoker applications.

## 3. Process stage

- [ ] 3.1 Normalise `tenavu.process.stage` in `LogEvent.accept`, after masking and before the schema check, with one static function `LogEvent.processStage(String)` that returns null for a value to leave out; the warning for a stage left out says it is empty after normalising. "Upper case", "Masked stage", "Nothing left", and "All set", "Rejected values", "Masked into an invalid value" still passing: `LogEventTest` (unit); "Scope": `OutboundCallTest` (unit); the contract's `process_stage` vectors: `TracePointVectorsTest` (unit, the rule added to its list, calling `LogEvent.processStage` directly because the inputs are already after the data policy; null is "left out"); "Caller's fields" (outbound-request-logging): `log-request-test-suite.xml` (MUnit), its payload changed to `as_it_was_before` so every field it checks keeps the value read before the call.

## 4. Benchmark

- [ ] 4.1 `EventBenchmark` keeps its `json` cases, calling `EventWriter` without a format; the `text` cases and `src/bench/loop-text` go; `src/bench/loop-json` drops `tenavu.log.format` from its properties, from the labels its suite prints and from its pom comment. Verify: `mvn -Pbench test-compile` compiles; the figures in `docs/performance.md` for `json` stay as measured on 2026-12-04 (no rerun: the `json` path does not change).

## 5. Documentation and checks

- [ ] 5.1 README: `### Renderings` becomes `### DEBUG headers`, keeping the `tenavu.log.headers` paragraph, and the properties table's link follows it; the `tenavu.log.format` row, `log-to-target` ("whatever `tenavu.log.format` says"), "whatever the rendering" in the size note, the build paragraph on `src/it`, the MDC export under "Not verified", the `processStage` row (normalised, contract §1 "Process stage"), the pinned contract commit and the copied vectors. `docs/architecture.md`, `docs/performance.md` (the `text` rows, the `loop-text` column, "two renderings"), ADR 7 marked superseded, new ADR 8.
- [ ] 5.2 `mvn clean verify` (Java 17, Mule CE settings) and `openspec validate --all --strict`.
- [ ] 5.3 After the code review: `openspec archive json-only-and-process-stage -y`, then rewrite the Purpose of `openspec/specs/event-rendering/spec.md` (a delta cannot change it) as one line of JSON, contract §1 "One line of JSON", the thread context untouched; `openspec validate --all --strict`. Verify: `grep -rniE "tenavu.log.format|render|text line|\`text\`|loop-text|mdc|thread context|TextRenderer" README.md docs src openspec/specs` finds only ADR 6 and ADR 7 (history), ADR 8, the REMOVED reasons kept in `openspec/changes/archive`, and the "One JSON line" requirement and its scenario "Runtime's entries" in `event-rendering`.
