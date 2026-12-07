## MODIFIED Requirements

### Requirement: Public names
The extension SHALL be `Tenavu Logger`, prefix `tenavu-logger`, namespace `http://tenavu.com/schema/mule/tenavu-logger`, operations `log` and `log-json`, and scope `log-request`. The operations SHALL require `message`; optional strings `level`, `eventName`, `tracePoint`, `processStage`, `outcome`, `outcomeCategory`, `loggerCategory`; optional, of any type, `businessKey`, `content`, `payload`, `messageAttributes`, `error`, `status`, `problem`, `failedStatuses`; the optional map `attributes`.

#### Scenario: Names in the schema
- **WHEN** the extension is built
- **THEN** its XML schema has that namespace, the two operations and the scope; the operations have those parameters with `message` required; the scope `loggerCategory`, `level`, `message`, `eventName`, `processStage`, `peer`, `payload`, `messageAttributes` and `attributes`, none required; none has another besides the `target` and `targetValue` Mule adds to `log-json` and the scope

#### Scenario: The old name
- **WHEN** a flow uses `tenavu-logger:log-to-target`
- **THEN** the XML is invalid against the schema

#### Scenario: Visible parameters
- **WHEN** a flow writes only `tracePoint` and `message`
- **THEN** the XML is valid and `payload`, `messageAttributes`, `error` and `status` take their defaults

### Requirement: The event
Each operation SHALL build one event of contract §1, valid against its schema: `level` (default `INFO`; a problem's status wins, `trace-point-context`) as the severity pair, `message` as `body`, `tenavu.correlation_id` from the Mule event and `tenavu.flow.name`. A `level` or `tracePoint` outside the contract's values SHALL be replaced by `INFO` or left out, with a warning. An absent or empty optional parameter adds no field; an empty or null `message` SHALL give an empty `body`.

#### Scenario: Minimal call
- **WHEN** a flow logs with only a message
- **THEN** the line written is valid against the schema and has no `tenavu.content`, `tenavu.payload` or `trace_id`

#### Scenario: Empty message
- **WHEN** `message` evaluates to an empty string
- **THEN** `body` is empty and the event is valid

#### Scenario: Unknown level
- **WHEN** `level` is `FATAL`
- **THEN** the event is `INFO` and one warning names `level`

#### Scenario: Sub-flow
- **WHEN** the operation runs in a sub-flow
- **THEN** `tenavu.flow.name` is the sub-flow's name

### Requirement: Writing the event
Both operations SHALL write the event to the logger of its category (`log-categories`) at its severity ("The event"), as the one JSON line `event-rendering` states, so the application's log configuration decides level and destination. When the level is not enabled, `log` SHALL do no masking work and write nothing; only the start map of `trace-point-context` and the summary's record are touched.

#### Scenario: Application log configuration
- **WHEN** the application routes `tenavu.logger` to a file at `INFO`
- **THEN** an `INFO` event is a line of that file and a `DEBUG` event is not

#### Scenario: Line breaks
- **WHEN** the message holds line breaks
- **THEN** the event is one line

#### Scenario: Nothing read when disabled
- **WHEN** `log` runs at a disabled level with `content` that cannot be read
- **THEN** nothing is written and no warning is logged

## ADDED Requirements

### Requirement: Error and partial defaults
`problem` SHALL have no default and `failedStatuses` SHALL default to `#[vars.tenavuFailedStatuses]`, both accepting expressions. The scope SHALL have neither.

#### Scenario: Statuses from the variable
- **WHEN** a hand-written `server.end` has `outcome` `partial`, no `failedStatuses`, and `vars.tenavuFailedStatuses` is `[503]`
- **THEN** the category is `technical`

#### Scenario: Not given
- **WHEN** an `error` is logged without `problem`
- **THEN** it has no `tenavu.problem.*` and no `tenavu.upstream.body`, and `level` and `status` act as before

### Requirement: Size of the error fields
An event over the size limit SHALL drop `tenavu.upstream.body` and then `tenavu.problem.causes` after `exception.stacktrace` and before the summary, as section 1 "Size" orders; dropped causes are counted in `tenavu.problem.causes_omitted`.

#### Scenario: Large body and causes
- **WHEN** 20 long causes and a long body pass the limit
- **THEN** the body goes first, then the causes, `causes_omitted` says 20 and `tenavu.truncated` is `true`
