# Tasks

## 1. Contract

- [ ] 1.1 tenavu-contract#14 merged (its own pull request, approved with this change at gate 1). Verify: its `scripts/check.py` and CI on `main`.
- [ ] 1.2 Move the pin to that commit, adding `vectors/rendering` and `vectors/trace-points` to the files `scripts/contract-files.sh` copies. Verify: `scripts/contract-files.sh check <tenavu-contract>`; `SchemaIT` and `EmittedLineIT` run against the new schema.

## 2. Event and context (plain Java)

- [ ] 2.1 New trace point values and the warning for old ones: "Rejected values", "All set", "Masked into an invalid value": `LogEventTest` (unit).
- [ ] 2.2 Context reader over foreign attribute objects (getters by name, cached; `MultiMap` headers): "Getter throws", "Not an HTTP flow", "Nothing to take": `ContextReaderTest` (unit, fake attribute classes).
- [ ] 2.3 Fields per trace point and the connector's fields: "Caller sends a status", "Internal step", "Unusable status", "Application outcome", "Not found and failure", "Handled not found and handled success", "Rejected application outcome", "Response of unknown length", "Handled error", "Unknown media type": `TracePointTest` (unit, every event checked against the pinned schema); the contract's `vectors/trace-points/fields.json`: `TracePointVectorsTest` (unit).
- [ ] 2.4 Start map: "End without start", "Full map", "Overlapping requests", "Second start": `FlowStartsTest` (unit, 10,002 entries; two threads); "Disabled end": `log-context-test-suite.xml`; observe and record in design.md whether a flow reached by `flow-ref` keeps the event id.
- [ ] 2.5 First record in design.md the `getFailingComponent()` string observed on CE 4.9.0 (an MUnit error handler). Error point from a fake `org.mule.runtime.api.message.Error`: "Secret and long description", "No error", "Stack trace", "Stack trace at ERROR", "Unknown failing component": `ErrorPointTest` (unit).
- [ ] 2.6 DEBUG details and the header list: "INFO reads nothing more" (a payload that throws), query redaction: `DebugDetailsTest` (unit); "Wrong list": `PropertiesTest` (unit).

## 3. Renderings

- [ ] 3.1 Text renderer: "One event, two renderings", "Awkward values", "Key order", "Control character", "Full correlation id", "INFO", "DEBUG": `TextRendererTest` (unit); the contract's `vectors/rendering/text.json`: `TextRenderingVectorsTest` (unit).
- [ ] 3.2 MDC: "Restored", "Appender fails": `TextRendererTest` with a capturing slf4j provider (unit); "Fields for an appender": `log-rendering-test-suite.xml` (MUnit) with a `%X{...}` pattern in `log4j2-test.xml`.
- [ ] 3.3 Property: "Default", "Wrong value": `PropertiesTest` (unit) and one deployment failure in `log-operation-test-suite.xml`.
- [ ] 3.4 "Text and target", "Masked value": `log-rendering-test-suite.xml` (MUnit).

## 4. Operations and scope (MUnit, CE 4.9.0)

- [ ] 4.1 New parameters, defaults and Advanced tab: "Names in the schema", "Visible parameters": `SchemaIT` (integration); "Switched off", "Call point outside the scope": `log-context-test-suite.xml`.
- [ ] 4.2 Server points over a real HTTP listener: "HTTP request", "Created", "Measured flow", "Request details", "Own list", "Timeout": `log-context-test-suite.xml` (MUnit; `tenavu.log.headers` set for "Own list" in a second suite).
- [ ] 4.3 Consumer points: "Scheduler", "VM listener", "No source": `log-context-test-suite.xml` (MUnit, VM connector added to the MUnit plugin dependencies).
- [ ] 4.4 Payload and content: "Enabled at DEBUG", "Other trace points", "INFO or not enabled", "Misspelt property", "No content", "JSON and Java values", "XML content", "Unaccepted Java value": `log-content-test-suite.xml` (MUnit, existing tests renamed to the new trace points); writing: "Application log configuration", "Line breaks", "Nothing read when disabled": `log-operation-test-suite.xml`; size: "Large content", "Large message", "Same drops in text": `log-content-test-suite.xml`.
- [ ] 4.5 Scope: "Successful call", "Retried call", "Level disabled", "Delayed call", "Connector error", "Error description", "Level disabled and the call fails", "Default messages", "Caller's fields", "Expression that fails", "Caller sends the same keys", "Caller's error type on success": `log-request-test-suite.xml` (MUnit, updated names); "Concurrent executions", "Error without a Mule type": `OutboundCallTest` (unit).
- [ ] 4.6 Scope context: "Call location", "Built request", "Three connectors", "VM publish", "Publish fails", "HTTP answer", "Write after a call", "Bodies at DEBUG", "Non-repeatable response": `log-request-http-test-suite.xml` (MUnit, HTTP, File and VM).
- [ ] 4.7 Every line written by the suites validates against the pinned schema: `EmittedLineIT` (integration), JSON lines and the JSON behind `log-to-target`.

## 5. Benchmark

- [ ] 5.1 JMH benchmarks in test scope under the `bench` profile: event at INFO with and without context, `json` vs `text` vs `text` with MDC, DEBUG with headers and a 4 KB payload. Verify: `mvn -Pbench verify` prints the table.
- [ ] 5.2 MUnit loop of 10,000 flows: no logger, core `logger`, `log` json, `log` text. Verify: the suite prints the times; both results and the machine in `docs/performance.md`.

## 6. Documentation and checks

- [ ] 6.1 README (parameters and their defaults, the nine trace points and what each fills, renderings and properties, how to switch context off, links to the new pin), `docs/architecture.md`, ADR 6 (context from default parameters and the start map), ADR 7 (renderings and the MDC), `docs/performance.md`. Verify: names match the generated XSD.
- [ ] 6.2 `mvn clean verify`, `openspec validate --all --strict`, `scripts/contract-files.sh check` pass.
