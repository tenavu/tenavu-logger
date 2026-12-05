## Purpose

The summary of an execution that its end carries, so that one line says what happened (contract section 1, "Summary").

## ADDED Requirements

### Requirement: Summary on the end
`server.end` and `consumer.end`, hand-written or automatic, SHALL carry `tenavu.summary` of their execution when a start of it was seen and there is a stage, a call or an error type to say, and no field otherwise. No other event SHALL carry it, and an attribute of that name from the application SHALL be left out.

#### Scenario: Hand-written end
- **WHEN** a flow logs `server.start`, a stage, a call in `log-request` and `server.end`
- **THEN** the end's summary has the stage and the call

#### Scenario: Automatic end
- **WHEN** automatic flows and calls are on and the flow has no element of the connector
- **THEN** the automatic `server.end` summarises its calls

#### Scenario: Nothing to say
- **WHEN** an execution has no stage, call or error
- **THEN** its end has no `tenavu.summary`

#### Scenario: No start
- **WHEN** a flow logs only `server.end`
- **THEN** it has no `tenavu.summary`

#### Scenario: Own attribute
- **WHEN** the application passes the attribute `tenavu.summary`
- **THEN** it is left out

### Requirement: What it says
The summary SHALL have `stages`, `calls` and `error.type`, from the whole execution: its flow, the flows it calls, parallel branches and error handlers that ran before the end. Stages come from `log`, `log-to-target` and `log-request`; calls, publishes included, from `log-request` and the automatic calls. A part with nothing SHALL be left out.

#### Scenario: Private flow and scatter-gather
- **WHEN** a stage is logged in a private flow and a call and a publish run in a `scatter-gather`
- **THEN** all three are in the summary

#### Scenario: Wrapped once
- **WHEN** automatic calls are on and `log-request` with a `processStage` wraps one call
- **THEN** the summary has that call once and the stage once

#### Scenario: After the end
- **WHEN** an `async` block calls after the end
- **THEN** that call is in no summary

#### Scenario: Second start
- **WHEN** a flow logs a stage and then a second `server.start`
- **THEN** the end's summary still has the stage

### Requirement: A call's entry
An entry SHALL hold `tenavu.connector`, `server.service.name`, `tenavu.duration_ms`, `error.type` and, where the call's own fields have them, `http.response.status_code`, `db.response.status_code` and `rpc.status_code`; what the call does not give is left out.

#### Scenario: HTTP and database
- **WHEN** an HTTP call answers 201 and an insert fails with a SQLSTATE
- **THEN** the first entry has the status, the second `error.type` and `db.response.status_code`

### Requirement: The execution's error
The summary's `error.type` SHALL be that of the error its end's outcome counts: the `error` of a hand-written end, or the error that left the flow for an automatic one.

#### Scenario: Failed call
- **WHEN** a call fails and the flow ends with that error
- **THEN** its entry has `error.type`, and so does the summary

#### Scenario: Handled error
- **WHEN** an `on-error-continue` handles a failed call and the end is automatic
- **THEN** the call's entry has `error.type` and the summary has none

### Requirement: Recorded below the level
A stage and a call SHALL be recorded also when their own events are not enabled by the log level, with no masking until the end.

#### Scenario: Calls at WARN
- **WHEN** `tenavu.logger.client` is `WARN` and a call succeeds
- **THEN** no `client.*` event is written and the end's summary has the call with its status and duration

#### Scenario: Stage below the level
- **WHEN** an `internal` event with a stage is below the level
- **THEN** the end's summary has the stage

### Requirement: Entries kept
The summary SHALL hold at most 20 stages and 20 calls and say how many of each were left out, a stage equal to the one before it counted once. A string longer than 64 code points SHALL be left out of its entry, never cut.

#### Scenario: Twenty five
- **WHEN** an execution logs 25 different stages and makes 25 calls
- **THEN** the summary has the first 20 of each and says 5 of each were left out

#### Scenario: Repeated stage
- **WHEN** the same stage is logged twice in a row
- **THEN** it appears once

#### Scenario: Long peer name
- **WHEN** a `peer` has 100 characters
- **THEN** the entry has no `server.service.name` and keeps the rest

### Requirement: Memory
What is held SHALL be released at its end, go when its start is dropped, and be at most 20,000 stages and calls across all executions; past that a further one is only counted as left out, with one warning.

#### Scenario: Released
- **WHEN** more than 20,000 entries are recorded by executions that end one after another
- **THEN** no warning is logged

#### Scenario: Ends that never come
- **WHEN** executions with no end record more than 20,000 entries
- **THEN** one warning is logged and later ends say what was left out

### Requirement: Size
An event over the size limit SHALL drop `tenavu.summary` after `tenavu.payload`, `tenavu.content` and `exception.stacktrace`, and SHALL set `tenavu.truncated`.

#### Scenario: Large content
- **WHEN** the end carries content that alone passes the limit
- **THEN** the content is dropped and the summary stays

#### Scenario: Still too large
- **WHEN** the event passes the limit without payload, content and stack trace
- **THEN** the summary is dropped too

### Requirement: Property
`tenavu.summary.enabled` SHALL be `true` or `false`, absent or empty meaning `true`; another value SHALL stop the deployment. When `false`, nothing SHALL be recorded.

#### Scenario: Off
- **WHEN** it is `false`
- **THEN** no end carries `tenavu.summary` and a disabled call reads nothing

#### Scenario: Wrong value
- **WHEN** it is `no`
- **THEN** the deployment fails, naming the property

### Requirement: Data
The summary SHALL be masked once, when the end is built, as a value outside `content` and `payload`; a stage SHALL then be normalised as `tenavu.process.stage` is. A masked value is recorded as `tenavu.summary` in `tenavu.masked_fields`.

#### Scenario: Secret in a peer name
- **WHEN** `peer` holds a card number
- **THEN** the summary holds it masked and `tenavu.masked_fields` has `tenavu.summary`

### Requirement: Never fails the flow
A failure while recording or building the summary SHALL leave it out with a warning, and SHALL NOT change an event's other fields or the flow.

#### Scenario: Recording fails
- **WHEN** reading a call's status throws
- **THEN** the flow's result is the same and the end is written
