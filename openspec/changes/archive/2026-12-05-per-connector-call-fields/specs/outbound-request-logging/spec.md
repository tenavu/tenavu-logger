## MODIFIED Requirements

### Requirement: Response fields
On `client.start` the scope SHALL add `tenavu.media_type` and, for `http`, `http.request.body.size` of `payload` without reading it. On a successful `client.end` of `http` it SHALL add `http.response.body.size` (the result's byte length, or else its `Content-Length` header) only when the result's attributes are the call's own (requirement "Attributes of the call").

#### Scenario: HTTP answer
- **WHEN** the scope wraps a GET that answers `200` with a 14-byte JSON body and `Content-Length: 14`
- **THEN** `client.end` holds `http.response.body.size` `14`, and `http.response.status_code` `200` (requirement "Fields per connector")

#### Scenario: Write after a call
- **WHEN** a scope wraps `file:write` after an HTTP call in the same flow
- **THEN** its `client.end` has no `http.*` field

### Requirement: Parameters of the scope
The scope SHALL accept `level`, `message`, `eventName`, `processStage`, `peer`, `payload` (default `#[payload]`), `messageAttributes` (default `#[attributes]`) and `attributes`, evaluated once before the inner processors. `peer` SHALL become `server.service.name`; `messageAttributes` SHALL serve only requirement "Attributes of the call". Without `message` the bodies SHALL be `Request started`, `Request finished`, `Request failed`, or `Message sent` and `Message not sent` for a publish.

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

## ADDED Requirements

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
