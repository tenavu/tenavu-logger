# Tasks

## 1. Contract

- [x] 1.1 `tenavu-contract` adds `tenavu.duration_ms` (its own pull request, merged first). Verify: its `scripts/check.py`.
- [x] 1.2 Move the pin to that commit. Verify: `scripts/contract-files.sh check <tenavu-contract>`.

## 2. Event

- [x] 2.1 Duration and the scope's error type in the event builder: "Caller sends the same keys", "Caller's error type on success": `LogEventTest` (unit), each event checked against the pinned schema.
- [x] 2.2 `OutboundCall`: "Concurrent executions", "Error without a Mule type", "Event cannot be built": `OutboundCallTest` (unit, fake chain and callback; the real copy and event builder, asserting on the lines).

## 3. Scope

- [x] 3.1 The scope in `LogOperations`. "Names in the schema": `SchemaIT` (integration). "Successful call", "Retried call", "Delayed call", "Connector error", "Error description", "Default messages", "Caller's fields", "Expression that fails", "Caller sends the same keys", "Caller's error type on success", "Result passes through", "Target", "Null result": `log-request-test-suite.xml` (MUnit, integration); `EmittedLineIT` validates every line written.
- [x] 3.2 "Level disabled", "Level disabled and the call fails": `log-request-test-suite.xml`, with the test logger at `INFO`.

## 4. Documentation and checks

- [x] 4.1 README (the scope, its events, what is inside the duration), the links to the contract moved to the new pin, `docs/architecture.md`, a new ADR for the scope. Verify: the names match the generated XSD.
- [x] 4.2 `mvn clean verify`, `openspec validate --all --strict`, `scripts/contract-files.sh check` pass.
