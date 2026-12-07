## 0. Contract

- [ ] 0.1 `tenavu-contract` pull request with the two changes of the proposal; merged. Verify: its `scripts/check.py`.
- [ ] 0.2 Move the pin and copies. Verify: `scripts/contract-files.sh check <tenavu-contract>`, `mvn clean verify`.

## 1. Probe

- [ ] 1.1 Throwaway MUnit on CE 4.9.0 for the two risks of design.md; write the result there.

## 2. Build (tests named per scenario)

- [ ] 2.1 `problem` fields, severity, status. Unit `ProblemFieldsTest`: Composite problem, Not a problem, Another trace point, Client and server errors, Queue consumer, Unusable status in the problem; `PublicTypesTest`/`WrittenParametersTest` and `SchemaIT`: In the schema, Not given.
- [ ] 2.2 Upstream body and database codes. Unit `ErrorPointTest`: JSON error body, Long binary and absent, Retried, Database or SOAP, Duplicate key after retries, No SQLException.
- [ ] 2.3 Size order. Unit `LogEventTest`: Large body and causes.
- [ ] 2.4 Flow name. MUnit in `src/test/munit`: Default handler, Private flow; unit `ErrorPointTest`: Unknown component.
- [ ] 2.5 Summary error. Unit `SummaryTest`: Failed expression, Failed call, No message, Handled error, Handled and logged, Hand-written end in a handler.
- [ ] 2.6 Partial. Unit `TracePointFieldsTest`: Technical part, Business parts or none; `AutomaticFlowsTest`: Partial, Error left the flow, Another value.

## 3. Close

- [ ] 3.1 README, docs/limits.md, architecture if touched. Verify: names match the schema.
- [ ] 3.2 `mvn clean verify`, `mvn clean verify -Pintegration`, `openspec validate --all --strict`.
