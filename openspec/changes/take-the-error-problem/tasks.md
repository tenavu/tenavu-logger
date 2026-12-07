## 0. Contract

- [ ] 0.1 `tenavu-contract` pull request with the six changes of the proposal; merged. Verify: its `scripts/check.py`.
- [x] 0.2 Move the pin and copies. Verify: `scripts/contract-files.sh check <tenavu-contract>` (the new `partial` vectors fail until 2.6).

## 1. Probe

- [x] 1.1 Throwaway MUnit on CE 4.9.0 for the two risks of design.md; write the result there.

## 2. Build (tests named per scenario)

- [x] 2.1 `problem` fields, severity, status. Unit `ProblemFieldsTest`: Composite problem, Not a problem, Another trace point, Forms of the problem, Client and server errors, Queue consumer, Unusable status in the problem; `SchemaIT`: Names in the schema (extended), The old name, Visible parameters; unit `ProblemFieldsTest`: Not given.
- [x] 2.2 Upstream body and database codes. MUnit: Not repeatable; unit `ErrorPointTest`: JSON error body, Long binary and absent, Retried, Database or SOAP, Duplicate key after retries, Database route of a composite, No SQLException.
- [x] 2.3 Size order and severity (the existing "The event" and "Writing the event" tests still pass). Unit `LogEventTest`: Large body and causes.
- [x] 2.4 Flow name. MUnit in `src/test/munit`: Default handler, Private flow, Calls in a handler; unit `ErrorPointTest`: Unknown component.
- [x] 2.5 Summary error. Unit `SummaryTest`: Failed expression, Failed call, No message, Handled error, Handled and logged, Hand-written end after the handler, Hand-written end in a handler.
- [x] 2.6 Partial. `TracePointVectorsTest` passes `cause_statuses` (Vectors); `TracePointFieldsTest`: Partial, Rejected request and timeout, Success. Unit `TracePointFieldsTest`: Technical part, Business parts or none, Statuses from the variable (MUnit); `AutomaticFlowsTest`: Partial, Error left the flow, Another value.

## 3. Close

- [x] 3.1 README, docs/limits.md, architecture if touched. Verify: names match the schema.
- [x] 3.2 `mvn clean verify`, `mvn clean verify -Pintegration`, `openspec validate --all --strict`.
