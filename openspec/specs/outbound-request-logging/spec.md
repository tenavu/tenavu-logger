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
The scope SHALL accept `level`, `message`, `eventName`, `processStage`, `peer`, `payload` (default `#[payload]`), `messageAttributes` (default `#[attributes]`), `attributes` and `loggerCategory`, read once before inner processors. `peer` SHALL become `server.service.name`; `messageAttributes` SHALL serve only requirement "Attributes of the call". Without `message`, bodies SHALL be `Request started`, `Request finished`, `Request failed`, or `Message sent` and `Message not sent` for a publish.

#### Scenario: Default messages
- **WHEN** no `message` is given, in a call that succeeds and in one that fails
- **THEN** the bodies are `Request started` and `Request finished`, then `Request started` and `Request failed`

#### Scenario: Caller's fields
- **WHEN** `message`, `eventName`, `processStage`, `peer` and an attribute are given and the call changes the payload they read
- **THEN** both events hold the values read before the call, `peer` as `server.service.name`

#### Scenario: Expression that fails
- **WHEN** the `message` expression fails
- **THEN** the flow gets that error, the inner processors do not run and no event is written

#### Scenario: No attributes before the call
- **WHEN** `messageAttributes` is `#[null]` and the scope wraps a `jms:consume` that receives a message
- **THEN** `client.end` holds `messaging.system.name` `jms`, and the consumed message's `messaging.destination.name` and `messaging.message.id`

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
`client.start` SHALL add `tenavu.media_type` and, for `http`, `http.request.body.size` of `payload`, unread. When the operation sends something that is not `#[payload]` and the scope's XML names no `payload`, it SHALL add neither, nor `tenavu.payload`. A successful `http` `client.end` SHALL add `http.response.body.size` (the result's length, or its `Content-Length`) only when the attributes are the call's own.

#### Scenario: HTTP answer
- **WHEN** the scope wraps a GET that answers `200` with a 14-byte JSON body and `Content-Length: 14`
- **THEN** `client.end` holds `http.response.body.size` `14`, and `http.response.status_code` `200` (requirement "Fields per connector")

#### Scenario: Write after a call
- **WHEN** a scope wraps `file:write` after an HTTP call in the same flow
- **THEN** its `client.end` has no `http.*` field

#### Scenario: The call builds its body
- **WHEN** the scope wraps an `http:request` with its own `http:body` and names no `payload`
- **THEN** `client.start` has no `http.request.body.size` and no `tenavu.media_type`

#### Scenario: The scope names the payload
- **WHEN** the scope sets `payload` to what the call sends
- **THEN** `client.start` has the size and media type of it

### Requirement: DEBUG in the scope
When the scope writes at DEBUG or TRACE, a successful `client.end` of `http` SHALL add the listed response headers (contract §1 "DEBUG"); with `tenavu.payload.enabled` `true`, `client.start` SHALL add `payload` as `tenavu.payload` and a successful `client.end` the result's payload, masked when it is repeatable or already in memory and `[REDACTED]` with a warning otherwise. At INFO or above it SHALL read none of them.

#### Scenario: Bodies at DEBUG
- **WHEN** the scope, with `level` `DEBUG` and the logger at DEBUG, wraps an HTTP POST with payloads enabled
- **THEN** `client.start` holds the masked request body, `client.end` the masked response body and `http.response.header.content-type`, and the flow reads the whole response

#### Scenario: Non-repeatable response
- **WHEN** the response is a non-repeatable stream
- **THEN** `client.end` has `tenavu.payload` `[REDACTED]`, a warning is logged and the flow reads the whole response

### Requirement: Attributes of the call
The scope SHALL read once, from the extension model, the wrapped operation's declared attributes type. After a successful call it SHALL read the attributes only as that type allows and when they are another object than `messageAttributes`: never for a void type; for a class, when their class, a superclass or an interface has its name; with no class, whenever they are (a null `messageAttributes` included). With no model, only `http`'s. A DB result: only when it is another object than `payload`.

#### Scenario: Call with a target
- **WHEN** a scope wraps an `http:request`, `db:update` or `jms:consume` with a `target`, after a call of the same connector
- **THEN** its `client.end` holds none of the fields read from the earlier call's attributes or result

#### Scenario: Read after a call
- **WHEN** a scope wraps `file:read` after an HTTP call in the same flow
- **THEN** its `client.end` holds `file.size` and no `http.*` field

#### Scenario: Publish after a call
- **WHEN** a scope wraps `jms:publish` after an HTTP call in the same flow
- **THEN** its `producer.send` has no `http.*` and no `messaging.destination.name`

#### Scenario: Consume after a call
- **WHEN** a scope wraps `jms:consume` after an HTTP call in the same flow
- **THEN** its `client.end` holds the consumed message's `messaging.message.id` and no `http.*` field

#### Scenario: Attributes of another class
- **WHEN** a scope whose operation declares a class finds, after the call, attributes of an unrelated class
- **THEN** `client.end` has none of the fields read from attributes

#### Scenario: Declared class is a superclass
- **WHEN** the declared class is `AbstractFileAttributes` and the attributes after the call are a `LocalFileAttributes`
- **THEN** `client.end` holds `file.size`

#### Scenario: Declared class is an interface
- **WHEN** the declared type is the interface `FileAttributes` and the attributes after the call are a `LocalFileAttributes`, whose superclass implements it
- **THEN** `client.end` holds `file.size`

#### Scenario: Model read once
- **WHEN** a scope runs three times
- **THEN** the extension model is read once

#### Scenario: Same attributes after the call
- **WHEN** the attributes after a `jms:consume` are the same object as `messageAttributes`
- **THEN** `client.end` has no `messaging.destination.name`, `messaging.message.id` or `tenavu.messaging.*` field

#### Scenario: Model not readable
- **WHEN** reading the extension model throws, for a scope around `http:request` and one around `file:read`
- **THEN** the first `client.end` holds the status, the second has no `file.size`, and the calls run as before

### Requirement: Fields per connector
`client.start` and `client.end` SHALL carry the fields per connector of contract §1 for the wrapped operation's connector and name: on success from the call's own attributes or result, on failure from the first cause of each kind in the error's cause chain, as the contract's `call` vectors pin them. A value that cannot be read as the field's type (design.md), or one the schema rejects, SHALL be left out.

#### Scenario: Failed HTTP call
- **WHEN** the scope wraps a GET that answers `404`
- **THEN** `client.end` is `ERROR` with `HTTP:NOT_FOUND` and `http.response.status_code` `404`

#### Scenario: Refused HTTP call
- **WHEN** the scope wraps a GET to a port where nothing listens, after an HTTP call
- **THEN** `client.end` is `ERROR` with no `http.response.status_code`

#### Scenario: SOAP call
- **WHEN** the scope wraps a `wsc:consume` that answers
- **THEN** `client.start` and `client.end` hold `rpc.system.name` `soap`, and `client.end` holds `http.response.status_code` `200`

#### Scenario: SOAP 1.1 fault
- **WHEN** the service answers a SOAP 1.1 fault with code `Server`
- **THEN** `client.end` holds `rpc.status_code` `Server` and no `tenavu.soap.fault.subcode`

#### Scenario: SOAP 1.2 fault
- **WHEN** the service answers a SOAP 1.2 fault with code `Sender` and subcode `InvalidSku`
- **THEN** `client.end` holds `rpc.status_code` `Sender` and `tenavu.soap.fault.subcode` `InvalidSku`

#### Scenario: Database update
- **WHEN** the scope wraps a `db:update` that changes two rows
- **THEN** `client.start` and `client.end` hold `db.operation.name` `update`, and `client.end` holds `tenavu.db.affected_rows` `2`

#### Scenario: Database select
- **WHEN** the scope wraps a `db:select`
- **THEN** `client.end` holds `db.operation.name` `select` and no `tenavu.db.affected_rows`

#### Scenario: Database failure
- **WHEN** the scope wraps a `db:insert` that breaks a primary key in H2
- **THEN** `client.end` holds `db.response.status_code` `23505` and `tenavu.db.vendor_code` `23505`

#### Scenario: Message consumed
- **WHEN** the scope wraps a `jms:consume` that receives a message from `orders.in`
- **THEN** `client.start` and `client.end` hold `messaging.system.name` `jms`, and `client.end` holds `messaging.destination.name` `orders.in`, its `messaging.message.id`, `tenavu.messaging.redelivered` `false` and `tenavu.messaging.delivery_count` `1`

#### Scenario: Nothing to consume
- **WHEN** the scope wraps a `jms:consume` that times out with `JMS:TIMEOUT`
- **THEN** `client.end` is `ERROR` with `messaging.system.name` `jms` and no `messaging.destination.name`

#### Scenario: File and SFTP read
- **WHEN** a scope wraps `file:read` of a 12-byte file and another `sftp:read` of the same file
- **THEN** each `client.end` holds `file.size` `12`

### Requirement: Never in the fields
The scope SHALL NOT read into any event, at any level, what contract §1 "What a call's fields NEVER carry" names, nor a file's path, name or directory.

#### Scenario: Values in a database error
- **WHEN** a `db:insert` of `jane@example.com` and `Jane Doe` breaks a primary key, at DEBUG, and the flow's error handler logs `error` at DEBUG
- **THEN** no line of `tenavu.logger` or `com.tenavu.logger` holds either value or the statement

#### Scenario: Fault reason and user property
- **WHEN** a fault's reason names `SECRET-123`, and a consumed message has the user property `customerEmail`
- **THEN** no line of `tenavu.logger` or `com.tenavu.logger` holds `SECRET-123`, `customerEmail` or its value

#### Scenario: File name
- **WHEN** the scope wraps `file:read` of `customer-jane.txt`
- **THEN** no line of `tenavu.logger` or `com.tenavu.logger` holds `customer-jane`

### Requirement: Several operations in one scope
When the scope wraps more than one operation of the contract's connectors (`http`, `wsc`, `db`, `jms`, `file`, `sftp`), it SHALL write only the fields per connector known before the call, of the first operation, read nothing from the result's attributes or the error (no response size or headers either), and warn once, at its first execution, naming `log-request`.

#### Scenario: Two HTTP calls
- **WHEN** a scope wraps two `http:request`, the second answering `404`
- **THEN** its `client.end` has no `http.response.status_code`, and one warning names `log-request`

#### Scenario: Two HTTP answers
- **WHEN** a scope at DEBUG wraps two `http:request` that answer `200` with bodies of different sizes
- **THEN** its `client.end` has no `http.response.status_code`, `http.response.body.size` or `http.response.header.*`

#### Scenario: Call and validation
- **WHEN** a scope wraps `http:request` and then `validation:is-true`
- **THEN** its `client.end` holds the status and no warning is written

#### Scenario: Database then file
- **WHEN** a scope wraps `db:update` and then `file:write`
- **THEN** its events hold `db.operation.name` `update` and no `tenavu.db.affected_rows`
