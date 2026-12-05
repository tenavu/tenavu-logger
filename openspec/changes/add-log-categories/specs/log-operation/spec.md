## MODIFIED Requirements

### Requirement: Public names
The extension SHALL be `Tenavu Logger`, prefix `tenavu-logger`, namespace `http://tenavu.com/schema/mule/tenavu-logger`, operations `log` and `log-to-target`, and scope `log-request`. The operations SHALL require `message`; optional strings `level`, `eventName`, `tracePoint`, `processStage`, `outcome`, `outcomeCategory`, `loggerCategory`; optional, of any type, `businessKey`, `content`, `payload`, `messageAttributes`, `error`, `status`; the optional map `attributes`.

#### Scenario: Names in the schema
- **WHEN** the extension is built
- **THEN** its XML schema has that namespace, the two operations and the scope; the operations have those parameters with `message` required; the scope `loggerCategory`, `level`, `message`, `eventName`, `processStage`, `peer`, `payload`, `messageAttributes` and `attributes`, none required; none has another besides the `target` and `targetValue` Mule adds to `log-to-target` and the scope

#### Scenario: Visible parameters
- **WHEN** a flow writes only `tracePoint` and `message`
- **THEN** the XML is valid and `payload`, `messageAttributes`, `error` and `status` take their defaults

### Requirement: Writing the event
Both operations SHALL write the event to the logger of its category (`log-categories`) at `level`, as the one JSON line `event-rendering` states, so the application's log configuration decides level and destination. When the level is not enabled, `log` SHALL do no masking work and write nothing; only the start map of `trace-point-context` is touched.

#### Scenario: Application log configuration
- **WHEN** the application routes `tenavu.logger` to a file at `INFO`
- **THEN** an `INFO` event is a line of that file and a `DEBUG` event is not

#### Scenario: Line breaks
- **WHEN** the message holds line breaks
- **THEN** the event is one line

#### Scenario: Nothing read when disabled
- **WHEN** `log` runs at a disabled level with `content` that cannot be read
- **THEN** nothing is written and no warning is logged

### Requirement: Expressions and public function names
Every parameter but `loggerCategory` SHALL accept an expression, and the scope's `attributes` only an expression. The extension SHALL give the DataWeave functions `TenavuLogger::businessHeaders` and `TenavuLogger::businessProperties`.

#### Scenario: Called from a flow
- **WHEN** an expression calls each function by that name
- **THEN** it resolves and returns a map
