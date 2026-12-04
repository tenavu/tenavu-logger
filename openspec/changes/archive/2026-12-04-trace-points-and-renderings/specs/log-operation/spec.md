## MODIFIED Requirements

### Requirement: Public names
The extension SHALL be `Tenavu Logger`, prefix `tenavu-logger`, namespace `http://tenavu.com/schema/mule/tenavu-logger`, operations `log` and `log-to-target`, and scope `log-request`. The operations SHALL require `message`; optional strings `level`, `eventName`, `tracePoint`, `processStage`, `outcome`; optional, of any type, `content`, `payload`, `messageAttributes`, `error`, `status`; the optional map `attributes`. All accept expressions; the scope's `attributes` only an expression.

#### Scenario: Names in the schema
- **WHEN** the extension is built
- **THEN** its XML schema has that namespace, the two operations and the scope; the operations have those parameters with `message` required; the scope `level`, `message`, `eventName`, `processStage`, `peer`, `payload` and `attributes`, none required; none has another besides the `target` and `targetValue` Mule adds to `log-to-target` and the scope

#### Scenario: Visible parameters
- **WHEN** a flow writes only `tracePoint` and `message`
- **THEN** the XML is valid and `payload`, `messageAttributes`, `error` and `status` take their defaults

### Requirement: Optional event fields
`eventName` SHALL set `otel.event.name`, `tracePoint` `tenavu.trace_point` (one of the contract's values, as `trace-point-context` limits them), `processStage` `tenavu.process.stage` and `outcome` `tenavu.outcome`. A value the schema rejects after masking, an old trace point and the event name `tenavu.audit` SHALL be left out with a warning naming the field.

#### Scenario: All set
- **WHEN** all four hold accepted values
- **THEN** the event holds the four fields

#### Scenario: Rejected values
- **WHEN** `eventName` is `tenavu.audit`, `outcome` is `Not Ok` and `tracePoint` is `START`
- **THEN** none of the three is written, warnings name each and the event is valid

#### Scenario: Masked into an invalid value
- **WHEN** `outcome` holds a card number after a letter
- **THEN** `tenavu.outcome` is left out and no line holds the number

### Requirement: Content forms
`content` SHALL become `tenavu.content`, read by its media type whatever its Java class: `application/json` and `+json` masked as JSON, Java values by structure, `text/plain` as a string. Any other type, a Java value the data policy does not accept, or content that cannot be read SHALL become `[REDACTED]` at that place. Without `content` the event SHALL have no `tenavu.content`.

#### Scenario: JSON and Java values
- **WHEN** the same object with a `password` is given as JSON, as a JSON string with that media type and as a Java value
- **THEN** all three events hold the object without the password

#### Scenario: XML content
- **WHEN** `content` is `text/xml` or `application/xml` with a `password`
- **THEN** `tenavu.content` is `[REDACTED]`

#### Scenario: Unaccepted Java value
- **WHEN** a Java value holds a date
- **THEN** the date is `[REDACTED]` and the rest is written

#### Scenario: No content
- **WHEN** the payload holds data, `content` is not given and the level is INFO
- **THEN** the event has no `tenavu.content` and no `tenavu.payload`

### Requirement: Payload
`payload` SHALL become `tenavu.payload`, read as `content`, only on `server.*` and `consumer.*` events written at DEBUG or TRACE with `tenavu.payload.enabled` `true` (contract §1, §2); otherwise it SHALL NOT be read. The scope's bodies are in `outbound-request-logging`. A value of that property other than `true` or `false` SHALL fail the deployment.

#### Scenario: Enabled at DEBUG
- **WHEN** the property is `true` and `server.start` is logged with `level` `DEBUG` and the logger at DEBUG
- **THEN** the event holds the masked request payload

#### Scenario: Other trace points
- **WHEN** the property is `true` and `internal`, `error` or no trace point is logged at `DEBUG`
- **THEN** the event has no `tenavu.payload`

#### Scenario: INFO or not enabled
- **WHEN** the event is written at `INFO` with the logger at DEBUG, or the property is absent
- **THEN** the event has no `tenavu.payload`

#### Scenario: Misspelt property
- **WHEN** `tenavu.payload.enabled` is `yes`
- **THEN** the deployment fails naming the property

### Requirement: Event size
The event SHALL be limited as contract §1 "Size" states, with its default limit, measured on the event's JSON in UTF-8 whatever the rendering. `tenavu.masked_fields` SHALL keep the paths of what was dropped.

#### Scenario: Large content
- **WHEN** `content` makes the event larger than the limit
- **THEN** the event has no `tenavu.content` and `tenavu.truncated` is `true`

#### Scenario: Large message
- **WHEN** the message alone is over the limit
- **THEN** the event is written whole with `tenavu.truncated` `true`

#### Scenario: Same drops in text
- **WHEN** the same large event is written in `json` and in `text`
- **THEN** both have the same fields dropped and `tenavu.truncated` `true`

### Requirement: Writing the event
Both operations SHALL write the event to the logger `tenavu.logger` at `level`, in the rendering `event-rendering` states, so the application's log configuration decides level and destination; the `json` rendering and the first line of `text` SHALL each be one line. When the level is not enabled, `log` SHALL do no masking work and write nothing; only the start map of `trace-point-context` is touched.

#### Scenario: Application log configuration
- **WHEN** the application routes `tenavu.logger` to a file at `INFO`
- **THEN** an `INFO` event is a line of that file and a `DEBUG` event is not

#### Scenario: Line breaks
- **WHEN** the message holds line breaks, once in `json` and once in `text`
- **THEN** each event is one line

#### Scenario: Nothing read when disabled
- **WHEN** `log` runs at a disabled level with `content` that cannot be read
- **THEN** nothing is written and no warning is logged

## ADDED Requirements

### Requirement: Context parameters
`payload`, `messageAttributes`, `error` and `status` SHALL default to `#[payload]`, `#[attributes]`, `#[error]` and `#[vars.httpStatus]`, in the Advanced tab, and SHALL be read only as `trace-point-context` states. An application MAY set any of them to another expression or to `#[null]`.

#### Scenario: Switched off
- **WHEN** `messageAttributes` is `#[null]` and an HTTP flow logs `server.start`
- **THEN** the event has no `http.request.method` and is valid
