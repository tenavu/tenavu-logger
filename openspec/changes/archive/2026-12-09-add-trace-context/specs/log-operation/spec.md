## MODIFIED Requirements

### Requirement: The event
Each operation SHALL build one event of contract §1, valid against its schema: `level` (default `INFO`; a problem's status wins, `trace-point-context`) as the severity pair, `message` as `body`, `tenavu.correlation_id` from the Mule event and `tenavu.flow.name`. A `level` or `tracePoint` outside the contract's values SHALL be replaced by `INFO` or left out, with a warning. An absent or empty optional parameter adds no field; an empty or null `message` SHALL give an empty `body`.

#### Scenario: Minimal call
- **WHEN** a flow logs with only a message
- **THEN** the line written is valid against the schema and has no `tenavu.content` or `tenavu.payload`, and no `trace_id` when the runtime gives no trace context

#### Scenario: Empty message
- **WHEN** `message` evaluates to an empty string
- **THEN** `body` is empty and the event is valid

#### Scenario: Unknown level
- **WHEN** `level` is `FATAL`
- **THEN** the event is `INFO` and one warning names `level`

#### Scenario: Sub-flow
- **WHEN** the operation runs in a sub-flow
- **THEN** `tenavu.flow.name` is the sub-flow's name
