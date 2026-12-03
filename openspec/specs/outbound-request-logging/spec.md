# outbound-request-logging Specification

## Purpose
The scope of tenavu-logger around an outbound call: the log events written when it starts and ends, and how long it took.

## Requirements

### Requirement: Events around the call
Each execution of `log-request` SHALL write a `BEFORE_REQUEST` event before its first inner processor runs and, when they all succeed, an `AFTER_REQUEST` event after the last. Both SHALL be built, masked, limited and written as `log-operation` states, at `level` (default `INFO`).

#### Scenario: Successful call
- **WHEN** the inner processors succeed
- **THEN** a `BEFORE_REQUEST` and then an `AFTER_REQUEST` event are written at `INFO`, valid against the schema, with the same correlation id and flow name

#### Scenario: Retried call
- **WHEN** the scope is inside `until-successful` and a failed call is retried
- **THEN** each attempt writes its own pair of events

#### Scenario: Level disabled
- **WHEN** `level` is `DEBUG`, the logger is at `INFO` and the call succeeds
- **THEN** the inner processors run and no event is written

### Requirement: Duration
The `AFTER_REQUEST` event SHALL carry `tenavu.duration_ms` as contract §1 "Outbound calls" defines it, measured from just before the first inner processor to the end of the last or to the error, of that execution only.

#### Scenario: Delayed call
- **WHEN** the inner processors take at least 200 ms
- **THEN** `AFTER_REQUEST` has a duration of at least 200 and `BEFORE_REQUEST` has none

#### Scenario: Concurrent executions
- **WHEN** a slow and a fast execution of the same scope overlap
- **THEN** each `AFTER_REQUEST` carries its own correlation id, the slow one's duration is at least its delay and the fast one's is below that delay

### Requirement: Failed call
When an inner processor raises an error, `AFTER_REQUEST` SHALL be written at `ERROR`, whatever `level` is, with the duration and the Mule error type as `error.type`, left out when there is none the schema accepts, and with no description or message of the error. The same error SHALL then reach the flow's error handling.

#### Scenario: Connector error
- **WHEN** an inner processor raises `FILE:ILLEGAL_PATH`
- **THEN** `AFTER_REQUEST` is `ERROR` with that `error.type` and a duration, and an `on-error-continue` of that type handles it

#### Scenario: Error without a Mule type
- **WHEN** the call fails with an error that has no Mule error type
- **THEN** `AFTER_REQUEST` is written at `ERROR` with a duration and no `error.type`, and the same error goes on

#### Scenario: Error description
- **WHEN** the error's description holds a password
- **THEN** no event holds the description

#### Scenario: Level disabled and the call fails
- **WHEN** `level` is `DEBUG`, the logger is at `INFO` and the call fails
- **THEN** only the `AFTER_REQUEST` `ERROR` event is written

### Requirement: Parameters of the scope
The scope SHALL accept `level`, `message`, `eventName`, `processStage` and `attributes`, as the parameters of `log`, evaluated once before the inner processors and used by both events. When `message` is absent, null or empty, `body` SHALL be `Request started`, `Request finished` or, on failure, `Request failed`.

#### Scenario: Default messages
- **WHEN** no `message` is given, in a call that succeeds and in one that fails
- **THEN** the bodies are `Request started` and `Request finished`, then `Request started` and `Request failed`

#### Scenario: Caller's fields
- **WHEN** `message`, `eventName`, `processStage` and an attribute are given and the call changes the payload they read
- **THEN** both events hold the values read before the call

#### Scenario: Expression that fails
- **WHEN** the `message` expression fails
- **THEN** the flow gets that error, the inner processors do not run and no event is written

### Requirement: Fields the scope fills
`tenavu.trace_point`, `tenavu.duration_ms` and `error.type` SHALL be the scope's own. An entry of `attributes` with one of those keys SHALL be left out of both events, also of a successful call, with the warning `log-operation` states. The scope SHALL NOT add `content` or `payload`.

#### Scenario: Caller sends the same keys
- **WHEN** `attributes` holds `tenavu.duration_ms` and `error.type` `APP:OTHER` and the call fails
- **THEN** `BEFORE_REQUEST` has neither, `AFTER_REQUEST` holds the scope's duration and the real error type, and a warning names each rule

#### Scenario: Caller's error type on success
- **WHEN** `attributes` holds `error.type` and the call succeeds
- **THEN** neither event has `error.type`

### Requirement: Logging does not change the call
Without `target`, the payload, attributes and variables after the scope SHALL be those the inner processors produced. With `target`, as Mule does for a scope, the variable gets their result and the rest is as before the scope. A failure while building or writing an event SHALL NOT raise an error, skip the inner processors or change their result or error.

#### Scenario: Result passes through
- **WHEN** the inner processors read a JSON file, which sets payload and attributes, and set a variable
- **THEN** the flow after the scope sees that payload, its media type, those attributes and the variable

#### Scenario: Target
- **WHEN** the scope has a `target` and its processors set the payload and a variable
- **THEN** the target variable holds that payload, the payload is the one from before and the inner variable does not exist

#### Scenario: Null result
- **WHEN** the inner processors return a null payload
- **THEN** the payload after the scope is null

#### Scenario: Event cannot be built
- **WHEN** reading an attribute value throws
- **THEN** the call runs, its result passes through and the events written hold no such value
