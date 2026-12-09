# log-operation Specification

## Purpose
The Mule operations of tenavu-logger: building the contract's log event from a flow, masking it with the application's data policy and writing it to the application's log.

## Requirements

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

### Requirement: Expressions and public function names
Every parameter but `loggerCategory` SHALL accept an expression, and the scope's `attributes` only an expression. The extension SHALL give the DataWeave functions `TenavuLogger::businessHeaders` and `TenavuLogger::businessProperties`.

#### Scenario: Called from a flow
- **WHEN** an expression calls each function by that name
- **THEN** it resolves and returns a map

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

### Requirement: Application identity
`service.name` SHALL be the application name, `deployment.environment.name` the property `tenavu.environment.name` and `service.version` the property `tenavu.service.version` when not empty. A missing or empty `tenavu.environment.name` SHALL fail the deployment, naming the property.

#### Scenario: Identity from the application
- **WHEN** the application sets both properties
- **THEN** the event holds its name, environment and version

#### Scenario: No environment
- **WHEN** `tenavu.environment.name` is not set
- **THEN** the deployment fails naming the property

### Requirement: Optional event fields
`eventName` SHALL set `otel.event.name`, `tracePoint` `tenavu.trace_point` (one of the contract's values, as `trace-point-context` limits them), `processStage` `tenavu.process.stage`, normalised as "Process stage" states before the schema checks it, and `outcome` `tenavu.outcome`. A value the schema rejects after masking, an old trace point and the event name `tenavu.audit` SHALL be left out with a warning naming the field.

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
`content` SHALL become `tenavu.content`, read by its media type whatever its Java class: `application/json`, `text/json` and `+json` masked as JSON, Java values by structure, `text/plain` as a string; `payload`, the upstream body of an error and a business key SHALL read the same JSON types. Any other type, a Java value the data policy does not accept, or content that cannot be read SHALL become `[REDACTED]` at that place. Without `content` the event SHALL have no `tenavu.content`.

#### Scenario: JSON and Java values
- **WHEN** the same object with a `password` is given as JSON, as a JSON string with that media type and as a Java value
- **THEN** all three events hold the object without the password

#### Scenario: JSON typed text/json
- **WHEN** `content` is an object with a `password`, typed `text/json`
- **THEN** `tenavu.content` holds the object without the password

#### Scenario: XML content
- **WHEN** `content` is `text/xml` or `application/xml` with a `password`
- **THEN** `tenavu.content` is `[REDACTED]`

#### Scenario: Unaccepted Java value
- **WHEN** a Java value holds a date
- **THEN** the date is `[REDACTED]` and the rest is written

#### Scenario: No content
- **WHEN** the payload holds data, `content` is not given and the level is INFO
- **THEN** the event has no `tenavu.content` and no `tenavu.payload`

### Requirement: Large input
A JSON or text `content` or `payload` over 1 MiB SHALL NOT be parsed and SHALL become `[REDACTED]`, with a warning naming the field.

#### Scenario: Two megabytes
- **WHEN** `content` is a 2 MiB JSON document
- **THEN** `tenavu.content` is `[REDACTED]`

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

### Requirement: The Mule message is not changed
`log` SHALL leave the payload, attributes and variables as they were. A repeatable stream given as `content` or `payload` SHALL stay readable by the next processor. A stream that is not repeatable SHALL NOT be read and SHALL become `[REDACTED]`, with a warning.

#### Scenario: Message untouched
- **WHEN** a flow logs a repeatable-stream payload as `content` with `log`
- **THEN** the next processor reads the same payload

#### Scenario: Non-repeatable stream
- **WHEN** a payload from a source with a non-repeatable strategy is given as `content`
- **THEN** `tenavu.content` is `[REDACTED]` and the next processor reads the whole payload

### Requirement: Returning the event
`log-json` SHALL build the same event and return it as `application/json`, also when the level is not enabled in the log. As any Mule operation that returns a value, without `target` it replaces the payload. While the settings cannot be used (connector-config) it SHALL return null.

#### Scenario: Target
- **WHEN** a flow uses `log-json` with `target`
- **THEN** the variable holds the event written to the log and the payload is unchanged

#### Scenario: No target
- **WHEN** a flow uses `log-json` without `target`
- **THEN** the payload is the event

#### Scenario: Level disabled
- **WHEN** the logger is at `INFO` and `log-json` runs at `DEBUG`
- **THEN** nothing is written and the event is returned

#### Scenario: Unusable settings
- **WHEN** the element and a property differ and a flow uses `log-json` without `target`
- **THEN** the payload is null and the flow goes on

### Requirement: Attributes
Each entry of `attributes` SHALL be a top-level field. Before masking, an entry SHALL be left out when the schema rejects its key (contract §1 "What a call's fields NEVER carry"), its key starts with `tenavu.` or `otel.`, is `trace_id` or `span_id`, or is one the operation fills. After masking, one whose value the schema rejects SHALL be left out. A null value is left out silently.

#### Scenario: Semantic convention attributes
- **WHEN** `http.request.method` and `com.acme.order_id` are passed
- **THEN** both are in the event

#### Scenario: Rejected entries
- **WHEN** `service.name`, `tenavu.outcome`, `trace_id`, `orderId` and `http.response.status_code` `"abc"` are passed
- **THEN** none changes the event, which is valid, and one warning is logged for each rule that left an entry out

#### Scenario: Keys a call never writes
- **WHEN** `db.query.text` is passed at DEBUG, and `file.name` at INFO and at DEBUG
- **THEN** only the DEBUG event holds `file.name`, and one warning names each key left out

### Requirement: Warnings
The operations' own warnings SHALL go to the logger `com.tenavu.logger`, once per operation element, field and rule, and SHALL NOT hold a value. They SHALL name an attribute key only when masking leaves that key unchanged. The data policy's warnings about a failed masking are not part of this.

#### Scenario: Card number as a key
- **WHEN** an attribute key holds a card number and is rejected
- **THEN** no log line holds the number

### Requirement: Masking the event
Every value a caller supplies or the flow name fills SHALL be masked once, as contract §2 states for its place: `content` and `payload` by section, the rest as values outside them. `tenavu.masked_fields` SHALL be as contract §1 defines it, in the order body and attributes, content, payload. The stack trace rule of contract §2 "Floor" SHALL hold.

#### Scenario: Masked everywhere
- **WHEN** the message, `processStage`, an attribute and the content each hold an e-mail address
- **THEN** none is in the line and `tenavu.masked_fields` names the four places

#### Scenario: Stack trace at ERROR
- **WHEN** `exception.stacktrace` is passed at `ERROR`
- **THEN** the event has no stack trace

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

### Requirement: Failures after the parameters
Once Mule has evaluated the parameters, a failure while masking or building SHALL NOT raise an error in the flow: what failed SHALL become `[REDACTED]`. An expression that fails or cannot be coerced is a Mule error of the flow.

#### Scenario: Unreadable content
- **WHEN** reading `content` throws
- **THEN** the flow continues, `tenavu.content` is `[REDACTED]`, one warning names the field and the error class, and no log line holds the value

### Requirement: Policy loading
The policy SHALL be loaded at deployment, once per application, from the application's resources and those of its jars, with no `sharedLibraries`, and the log SHALL say which `tenavu/policy.yaml` was loaded or that none was found. A policy or pack that cannot load SHALL fail the deployment.

#### Scenario: Company policy from a jar
- **WHEN** the application's policy extends a policy that a dependency jar holds
- **THEN** the application deploys, the jar's rules mask and one log line names the `tenavu/policy.yaml` loaded

#### Scenario: Invalid policy
- **WHEN** the application's policy is invalid
- **THEN** the deployment fails naming the file

#### Scenario: Several operations
- **WHEN** an application with many operations that ask for `hash` without a key masks values
- **THEN** one warning about the key is logged

### Requirement: Hash key
The key SHALL be read as the secure property `tenavu.policy.hash_key` and, when that is absent, as the property of that name, which is how a platform's protected property arrives.

#### Scenario: Secure property
- **WHEN** the key is set only in a secure properties file
- **THEN** `hash` uses it

#### Scenario: No key
- **WHEN** neither exists and a policy asks for `hash`
- **THEN** values are redacted

### Requirement: Context parameters
`payload`, `messageAttributes`, `error` and `status` SHALL default to `#[payload]`, `#[attributes]`, `#[error]` and `#[vars.httpStatus]`, in the Advanced tab, and SHALL be read only as `trace-point-context` states. An application MAY set any of them to another expression or to `#[null]`.

#### Scenario: Switched off
- **WHEN** `messageAttributes` is `#[null]` and an HTTP flow logs `server.start`
- **THEN** the event has no `http.request.method` and is valid

### Requirement: Process stage
`processStage` of `log`, `log-json` and `log-request` SHALL be written as `tenavu.process.stage` in the form contract §1 "Process stage" states, normalised after masking, as the contract's `process_stage` vectors pin it. A non-empty value that is empty after normalising SHALL be left out with a warning naming `processStage`; an empty value adds no field, as for any optional parameter.

#### Scenario: Upper case
- **WHEN** `log` runs with `processStage` `CARD_AUTHORISATION`
- **THEN** the event holds `tenavu.process.stage` `card_authorisation`

#### Scenario: Masked stage
- **WHEN** `processStage` is an e-mail address
- **THEN** the event holds `tenavu.process.stage` `redacted` and `tenavu.masked_fields` names `tenavu.process.stage`

#### Scenario: Nothing left
- **WHEN** `processStage` is `--`
- **THEN** the event has no `tenavu.process.stage` and one warning names `processStage`

#### Scenario: Scope
- **WHEN** `log-request` runs with `processStage` `Card Authorisation`
- **THEN** its `client.start` and `client.end` hold `tenavu.process.stage` `card_authorisation`

### Requirement: Event size on the JSON
The event SHALL be limited as contract §1 "Size" states, with its default limit, measured on the event's JSON in UTF-8. `tenavu.masked_fields` SHALL keep the paths of what was dropped.

#### Scenario: Large content
- **WHEN** `content` makes the event larger than the limit
- **THEN** the event has no `tenavu.content` and `tenavu.truncated` is `true`

#### Scenario: Large message
- **WHEN** the message alone is over the limit
- **THEN** the event is written whole with `tenavu.truncated` `true`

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
