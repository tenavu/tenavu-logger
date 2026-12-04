# outbound-request-logging Specification

## Purpose
The scope of tenavu-logger around an outbound call: the log events written when it starts and ends, and how long it took.

## Requirements

### Requirement: Events around the call
Each execution of `log-request` SHALL write a `client.start` event before its first inner processor runs and, when they all succeed, a `client.end` event after the last, unless the call is a publish (requirement "Producer send"). Both SHALL be built, masked, limited and written as `log-operation` states, at `level` (default `INFO`).

#### Scenario: Successful call
- **WHEN** the inner processors succeed
- **THEN** a `client.start` and then a `client.end` event are written at `INFO`, valid against the schema, with the same correlation id and flow name

#### Scenario: Retried call
- **WHEN** the scope is inside `until-successful` and a failed call is retried
- **THEN** each attempt writes its own pair of events

#### Scenario: Level disabled
- **WHEN** `level` is `DEBUG`, the logger is at `INFO` and the call succeeds
- **THEN** the inner processors run and no event is written

### Requirement: Duration
The `client.end` or `producer.send` event SHALL carry `tenavu.duration_ms` as contract §1 "Durations" defines it, measured from just before the first inner processor to the end of the last or to the error, of that execution only.

#### Scenario: Delayed call
- **WHEN** the inner processors take at least 200 ms
- **THEN** `client.end` has a duration of at least 200 and `client.start` has none

#### Scenario: Concurrent executions
- **WHEN** a slow and a fast execution of the same scope overlap
- **THEN** each `client.end` carries its own correlation id, the slow one's duration is at least its delay and the fast one's is below that delay

### Requirement: Failed call
When an inner processor raises an error, `client.end` (or `producer.send`) SHALL be written at `ERROR`, whatever `level` is, with the duration and the Mule error type as `error.type`, left out when there is none the schema accepts, and with no description or message of the error. The same error SHALL then reach the flow's error handling.

#### Scenario: Connector error
- **WHEN** an inner processor raises `FILE:ILLEGAL_PATH`
- **THEN** `client.end` is `ERROR` with that `error.type` and a duration, and an `on-error-continue` of that type handles it

#### Scenario: Error without a Mule type
- **WHEN** the call fails with an error that has no Mule error type
- **THEN** `client.end` is written at `ERROR` with a duration and no `error.type`, and the same error goes on

#### Scenario: Error description
- **WHEN** the error's description holds a password
- **THEN** no event holds the description

#### Scenario: Level disabled and the call fails
- **WHEN** `level` is `DEBUG`, the logger is at `INFO` and the call fails
- **THEN** only the `client.end` `ERROR` event is written

### Requirement: Parameters of the scope
The scope SHALL accept `level`, `message`, `eventName`, `processStage`, `peer`, `payload` (default `#[payload]`) and `attributes`, evaluated once before the inner processors and used by its events; `peer` SHALL become `server.service.name`. Without `message` the bodies SHALL be `Request started`, `Request finished`, `Request failed`, or `Message sent` and `Message not sent` for a publish.

#### Scenario: Default messages
- **WHEN** no `message` is given, in a call that succeeds and in one that fails
- **THEN** the bodies are `Request started` and `Request finished`, then `Request started` and `Request failed`

#### Scenario: Caller's fields
- **WHEN** `message`, `eventName`, `processStage`, `peer` and an attribute are given and the call changes the payload they read
- **THEN** both events hold the values read before the call, `peer` as `server.service.name`

#### Scenario: Expression that fails
- **WHEN** the `message` expression fails
- **THEN** the flow gets that error, the inner processors do not run and no event is written

### Requirement: Fields the scope fills
The fields of contract §1 for `client.*` and `producer.send` SHALL be the scope's own. An entry of `attributes` with one of those keys SHALL be left out of every event of the scope, with the warning `log-operation` states. The scope SHALL NOT add `content`; it SHALL add `payload` only as requirement "DEBUG in the scope" states.

#### Scenario: Caller sends the same keys
- **WHEN** `attributes` holds `tenavu.duration_ms` and `error.type` `APP:OTHER` and the call fails
- **THEN** `client.start` has neither, `client.end` holds the scope's duration and the real error type, and a warning names each rule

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

### Requirement: Connector of the call
At its first execution the scope SHALL find, through the configuration's component locations, the first operation inside it, depth-first by processor index, whose namespace is not `mule`, `ee` or `tenavu-logger`, and write on every event its prefix as `tenavu.connector` and its location (contract §1), cached per scope. Without one, the events SHALL have none of them.

#### Scenario: Call location
- **WHEN** a scope wraps `http:request` at line 40 of `payments.xml`
- **THEN** `client.start` and `client.end` hold `payments.xml`, `40` and that operation's path

#### Scenario: Built request
- **WHEN** a scope wraps `set-payload` and then `http:request`
- **THEN** its events hold `http`

#### Scenario: Three connectors
- **WHEN** one scope wraps `http:request`, another `file:write` inside a `try`, another only `set-payload`
- **THEN** their events hold `http`, `file` and no `tenavu.connector`

### Requirement: Producer send
When the first operation inside the scope is `publish` of `jms`, `anypoint-mq`, `amqp`, `vm`, `kafka` or `ibm-mq`, the scope SHALL write one `producer.send` event after the call instead of the pair, with `messaging.system.name` set to that prefix, the duration and, on failure, `error.type` at `ERROR`.

#### Scenario: VM publish
- **WHEN** the scope wraps `vm:publish` and it succeeds
- **THEN** one `producer.send` event is written with `vm`, `vm` and a duration, and no `client.*` event

#### Scenario: Publish fails
- **WHEN** the scope wraps `vm:publish` to a queue that does not exist
- **THEN** one `producer.send` event is written at `ERROR` with `error.type`

### Requirement: Response fields
On `client.start` the scope SHALL add `tenavu.media_type` and, for `http`, `http.request.body.size` of `payload` without reading it. On a successful `client.end` of `http` it SHALL add `http.response.status_code` and `http.response.body.size` (the result's byte length, or else its `Content-Length` header) from the result; for any other connector it SHALL NOT read the result's attributes.

#### Scenario: HTTP answer
- **WHEN** the scope wraps a GET that answers `200` with a 14-byte JSON body and `Content-Length: 14`
- **THEN** `client.end` holds `200` and `14`

#### Scenario: Write after a call
- **WHEN** a scope wraps `file:write` after an HTTP call in the same flow
- **THEN** its `client.end` has no `http.*` field

### Requirement: DEBUG in the scope
When the scope writes at DEBUG or TRACE, a successful `client.end` of `http` SHALL add the listed response headers (contract §1 "DEBUG"); with `tenavu.payload.enabled` `true`, `client.start` SHALL add `payload` as `tenavu.payload` and a successful `client.end` the result's payload, masked when it is repeatable or already in memory and `[REDACTED]` with a warning otherwise. At INFO or above it SHALL read none of them.

#### Scenario: Bodies at DEBUG
- **WHEN** the scope, with `level` `DEBUG` and the logger at DEBUG, wraps an HTTP POST with payloads enabled
- **THEN** `client.start` holds the masked request body, `client.end` the masked response body and `http.response.header.content-type`, and the flow reads the whole response

#### Scenario: Non-repeatable response
- **WHEN** the response is a non-repeatable stream
- **THEN** `client.end` has `tenavu.payload` `[REDACTED]`, a warning is logged and the flow reads the whole response
