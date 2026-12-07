# execution-summary Specification

## Purpose
The summary of an execution that its end carries, so that one line says what happened and where it failed (contract section 1, "Summary").

## Requirements

### Requirement: Summary on the end
`server.end` and `consumer.end`, hand-written or automatic, SHALL carry `tenavu.summary` of their execution when it is the first end with a `tenavu.duration_ms` and there is a stage, a call or an error to say, one only counted included, and no field otherwise. No other event SHALL carry it, and an attribute of that name from the application SHALL be left out.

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

#### Scenario: Two ends
- **WHEN** a flow logs `server.end` twice
- **THEN** only the first has `tenavu.summary`

#### Scenario: Own attribute
- **WHEN** the application passes the attribute `tenavu.summary`
- **THEN** it is left out

### Requirement: What it says
The summary SHALL have `stages`, `calls` and `error`, from the whole execution: its flow, the flows it calls, parallel branches and error handlers that ran before the end. Stages come from `log`, `log-json` and `log-request`; calls, publishes included, from `log-request` and the automatic calls. A part with nothing SHALL be left out.

#### Scenario: Private flow and scatter-gather
- **WHEN** a stage is logged in a private flow and a call and a publish run in a `scatter-gather`
- **THEN** all three are in the summary

#### Scenario: Wrapped once
- **WHEN** automatic calls are on and `log-request` with a `processStage` wraps one call
- **THEN** the summary has that call once and the stage once

#### Scenario: Own start in a referenced flow
- **WHEN** automatic flows are on and a referenced flow logs its own `server.start`, a stage and a call
- **THEN** the automatic end of the source's flow has both

#### Scenario: After the end
- **WHEN** an `async` block calls after the end
- **THEN** that call is in no summary

#### Scenario: Second start
- **WHEN** a flow logs a stage and then a second `server.start`
- **THEN** the end's summary still has the stage

### Requirement: A call's entry
An entry SHALL hold `tenavu.connector`, `server.service.name`, `tenavu.duration_ms`, `error.type`, the call's `tenavu.component.path`, `code.file.path` and `code.line.number` and, where the call's own fields have them, `http.response.status_code`, `db.response.status_code` and `rpc.status_code`; what the call does not give is left out.

#### Scenario: HTTP and database
- **WHEN** an HTTP call answers 201 and an insert fails with a SQLSTATE
- **THEN** the first entry has the status, the second `error.type` and `db.response.status_code`

#### Scenario: Status notified after the call completed
- **WHEN** an `http:request` with a `target` completes before the HTTP connector notifies its status
- **THEN** its entry is recorded at completion, once, without `http.response.status_code` (SW-362)

#### Scenario: Same system twice
- **WHEN** two HTTP calls go to the same peer
- **THEN** each entry has its own `code.line.number`

### Requirement: The execution's error
The summary's `error` SHALL describe the error the end was given (the `error` of a hand-written end, or the one that left the flow) or, without one, that of the last `error` event with an error that the execution logged with `log` or `log-json`, at any level. It holds `error.type`, `tenavu.component.path`, `code.file.path` and `code.line.number`; with `causes` as "An error with causes" states; what is not known is left out. It SHALL NOT hold a message, a description or a stack trace.

#### Scenario: Failed expression
- **WHEN** an expression fails in a flow with automatic events and no element of the connector
- **THEN** the end's `error` has the type and the failing processor's file and line

#### Scenario: Failed call
- **WHEN** a call fails and the flow ends with that error
- **THEN** its entry has `error.type`, and `error` has the type and the location

#### Scenario: No message
- **WHEN** the error's description quotes a URL with a token
- **THEN** no part of the description is in the summary

#### Scenario: Handled error
- **WHEN** an `on-error-continue` handles a failed call, logs nothing and the end is automatic
- **THEN** the call's entry has `error.type` and the summary has no `error`

#### Scenario: Handled and logged
- **WHEN** an `on-error-continue` logs `error`, below the level, and the end is automatic
- **THEN** the summary has `error` with that type and location

#### Scenario: Hand-written end after the handler
- **WHEN** an `on-error-continue` logs `error`, and the flow then logs another `error` with no error and `server.end`
- **THEN** the summary has the handled error

#### Scenario: Hand-written end in a handler
- **WHEN** a handler logs `server.end` with `error`
- **THEN** the summary has `error`

### Requirement: An error with causes
For an error with child errors, `error` SHALL also hold `causes`: each child's `error.type`, `tenavu.component.path`, `code.file.path` and `code.line.number`, nested children included, at most 5 and the rest counted.

#### Scenario: Scatter-gather
- **WHEN** a raised error in one route of a `scatter-gather` leaves the flow
- **THEN** `error` is `MULE:COMPOSITE_ROUTING` and its `causes` has that route's type, file and line

#### Scenario: Seven causes
- **WHEN** seven routes fail
- **THEN** `causes` has 5 and says 2 were left out

### Requirement: Recorded below the level
A stage and a call SHALL be recorded also when their own events are not enabled by the log level, with no masking until the end.

#### Scenario: Calls at WARN
- **WHEN** `tenavu.logger.client` is `WARN` and a call succeeds
- **THEN** no `client.*` event is written and the end's summary has the call with its status and duration

#### Scenario: Stage below the level
- **WHEN** an `internal` event with a stage is below the level
- **THEN** the end's summary has the stage

### Requirement: Entries kept
The summary SHALL hold at most 20 stages and 20 calls and count the rest; a failed call past 20 SHALL take the place of the latest successful one. A stage equal, as given, to the one before it is counted once. A path longer than 256 code points, or another string longer than 64, SHALL be left out, never cut.

#### Scenario: Twenty five
- **WHEN** an execution logs 25 different stages and makes 25 calls
- **THEN** the summary has the first 20 of each and says 5 of each were left out

#### Scenario: Late failure
- **WHEN** the 25th call is the only one that fails
- **THEN** it is among the 20 kept

#### Scenario: Repeated stage
- **WHEN** the same stage is logged twice in a row
- **THEN** it appears once

#### Scenario: Long peer name
- **WHEN** a `peer` has 100 characters
- **THEN** the entry has no `server.service.name` and keeps the rest

### Requirement: Memory
What is held SHALL be released at its end, go when its start is dropped, and be at most 20,000 stages and calls across all executions. At that bound the record of the eldest execution is dropped, with one warning, and that execution has no summary.

#### Scenario: Released
- **WHEN** more than 20,000 entries are recorded by executions that end one after another
- **THEN** no warning is logged

#### Scenario: Ends that never come
- **WHEN** executions with no end record more than 20,000 entries
- **THEN** one warning is logged and a later execution still has its summary

### Requirement: Size
An event over the size limit SHALL, after `tenavu.payload`, `tenavu.content` and `exception.stacktrace`, drop from the summary its stages, its successful calls, the other calls, the error's causes and then the summary, in that order, until it fits, counting what it dropped and setting `tenavu.truncated`.

#### Scenario: Large content
- **WHEN** the end carries content that alone passes the limit
- **THEN** the content is dropped and the summary stays

#### Scenario: Too many calls
- **WHEN** 20 failed and long calls make the end pass the limit
- **THEN** stages and calls go first and `error` with its file and line stays

### Requirement: Property
`tenavu.summary.enabled` SHALL be `true` or `false`, absent or empty meaning `true`; another value SHALL stop the deployment. When `false`, nothing SHALL be recorded.

#### Scenario: Off
- **WHEN** it is `false`
- **THEN** no end carries `tenavu.summary` and a disabled call reads nothing

#### Scenario: Wrong value
- **WHEN** it is `no`
- **THEN** the deployment fails, naming the property

### Requirement: Data
The floor and the detectors in effect SHALL apply once, when the end is built, to every string in the summary; strict mode, `allow`, `fields` and names do not. A stage is then normalised as `tenavu.process.stage` is. A masked value is recorded as `tenavu.summary` in `tenavu.masked_fields`; a summary that cannot be masked is left out.

#### Scenario: Secret in a peer name
- **WHEN** `peer` holds a card number
- **THEN** the summary holds it masked and `tenavu.masked_fields` has `tenavu.summary`

#### Scenario: Strict mode
- **WHEN** the policy is strict
- **THEN** the summary's connector, status and line are as recorded

### Requirement: Never fails the flow
A failure while recording or building the summary SHALL leave it out with a warning that names only the failure's class, and SHALL NOT change an event's other fields or the flow.

#### Scenario: Recording fails
- **WHEN** reading a call's status throws
- **THEN** the flow's result is the same and the end is written
