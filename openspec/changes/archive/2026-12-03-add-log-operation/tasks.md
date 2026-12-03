# Tasks

## 1. Contract

- [x] 1.1 `tenavu-contract` names `tenavu.environment.name` and `tenavu.service.version` and says when `trace_id`/`span_id` are written (its own pull request, merged first). Verify: its `scripts/check.py`.
- [x] 1.2 Move the pin to that commit. Verify: `scripts/contract-files.sh check <tenavu-contract>`.

## 2. Extension

- [x] 2.1 Packaging `mule-extension`, the `@Extension` class with its namespace, MUnit, failsafe and invoker in the build. "Names in the schema": `SchemaIT` (integration). Verify: `mvn clean verify` runs the existing JUnit tests, one MUnit suite and one invoker project, and fails with the suite folder removed and with the line file absent.
- [x] 2.2 Event building in plain Java: "Empty message", "Unknown level", "All set", "Rejected values", "Masked into an invalid value", "Semantic convention attributes", "Rejected entries", "Card number as a key", "Masked everywhere", "Stack trace at ERROR", "Large content", "Large message", "Unreadable content", "Two megabytes": `LogEventTest` (unit), each event checked against the pinned schema.
- [x] 2.3 Content forms: "JSON and Java values", "XML content", "Unaccepted Java value", "No content", "Enabled at DEBUG", "INFO or not enabled", "Non-repeatable stream": `log-content-test-suite.xml` (MUnit); the absent-property case in `src/it/company-policy`.
- [x] 2.4 Operations: "Minimal call", "Sub-flow", "Identity from the application", "Message untouched", "Target", "No target", "Level disabled", "Nothing read when disabled", "Application log configuration", "Line breaks": `log-operation-test-suite.xml` (MUnit), and `EmittedLineIT` (integration) validating every line it wrote against the schema.

## 3. Policy

- [x] 3.1 "Company policy from a jar", "Several operations", "No key": `src/it/company-policy` (invoker, e2e); "Secure property": not verified, as it needs the Secure Configuration Properties module; `PoliciesTest` covers the lookup order and `src/it/hash-key` the plain property. The company project also shows that the extension's own class loader does not see the jar's file, and its verify script looks for the policy log line.
- [x] 3.2 "No environment", "Misspelt property", "Invalid policy": `src/it/fail-no-environment`, `src/it/fail-payload-property`, `src/it/fail-invalid-policy` (invoker, e2e).

## 4. Verification and documentation

- [x] 4.1 With the approver's yes, a throwaway application on CloudHub 2.0: the event in the runtime log, the company policy, the failed deployment. Verify: evidence note in the brain vault.
- [x] 4.2 README (installing, operations, properties, verified runtimes, limits: input size, non-repeatable streams, `double` decimals, the correlation id), architecture, ADR 1 and a new ADR for the two operations. Verify: names match the generated XSD.
- [x] 4.3 `mvn clean verify`, `openspec validate --all --strict`, `scripts/contract-files.sh check` pass.
