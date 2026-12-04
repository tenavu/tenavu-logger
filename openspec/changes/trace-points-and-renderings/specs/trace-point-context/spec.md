## Purpose
What each trace point of `log` and `log-to-target` fills by itself from the Mule event (contract §1 "Trace points", "Durations", "Outcome"), what DEBUG adds, and how little it reads to do so.

## ADDED Requirements

### Requirement: Server start
On `server.start` the operation SHALL add, when held: `http.request.method`, `http.route` (the listener path) and `tenavu.client.id` (header `client_id`) from `messageAttributes`; `http.request.body.size` from the byte length of `payload` or else the `Content-Length` header; `tenavu.media_type` from the media type of `payload`. It SHALL NOT read the payload.

#### Scenario: HTTP request
- **WHEN** a flow with an HTTP listener on `/api/payments` receives a 412-byte JSON POST with header `client_id: abc` and logs `server.start`
- **THEN** the event holds `POST`, `/api/payments`, `abc`, `412` and `application/json`, and the next processor reads the whole body

#### Scenario: Nothing to take
- **WHEN** the request has no `client_id` and a chunked body of unknown length
- **THEN** the event has no `tenavu.client.id` and no `http.request.body.size`

#### Scenario: Not an HTTP flow
- **WHEN** `server.start` is logged in a flow whose attributes are not HTTP request attributes
- **THEN** the event has no `http.*` field and is valid

### Requirement: Server end
On `server.end` the operation SHALL add `http.response.status_code` from `status` when it is an integer from 100 to 599, `http.response.body.size` and `tenavu.media_type` from `payload` as on `server.start`, the flow duration, and `tenavu.outcome` as contract §1 "Outcome" states when `outcome` is not given. A `status` it cannot use SHALL be left out with a warning.

#### Scenario: Created
- **WHEN** the flow sets `vars.httpStatus` to `201` and logs `server.end`
- **THEN** the event holds `201` and `success`

#### Scenario: Not found and failure
- **WHEN** `server.end` is logged with status `404`, and in another flow in an error handler with status `504`
- **THEN** the outcomes are `not_found` and `failure`

#### Scenario: Application outcome
- **WHEN** `server.end` is logged with `outcome` `declined` and status `402`
- **THEN** `tenavu.outcome` is `declined`

#### Scenario: Unusable status
- **WHEN** `status` is `abc`, or no status is set and no error is present
- **THEN** the event has no `http.response.status_code`, the outcome is `success`, and the first case warns naming `status`

### Requirement: Consumer start
On `consumer.start` the operation SHALL add `tenavu.trigger`, and `messaging.system.name` for a messaging source, from the source of its flow as design.md lists, read once per flow; `tenavu.media_type`, and `messaging.message.body.size` for a messaging source, from `payload` without reading it.

#### Scenario: Scheduler
- **WHEN** a flow started by a scheduler logs `consumer.start`
- **THEN** `tenavu.trigger` is `timer` and there is no `messaging.*` field

#### Scenario: VM listener
- **WHEN** a flow started by a VM listener with a 3-byte text message logs `consumer.start`
- **THEN** the event holds `messaging`, `vm`, `text/plain` and `3`

#### Scenario: No source
- **WHEN** `consumer.start` is logged in a flow reached only by `flow-ref`
- **THEN** `tenavu.trigger` is `other`

### Requirement: Consumer end
On `consumer.end` the operation SHALL add the flow duration and, when `outcome` is not given, `tenavu.outcome`: `failure` when `error` holds an error, `success` otherwise.

#### Scenario: Handled error
- **WHEN** `consumer.end` is logged in an error handler
- **THEN** the outcome is `failure`

### Requirement: Flow duration
`server.start` and `consumer.start` SHALL record a start under the Mule event id, and the `server.end` or `consumer.end` of the same event SHALL write `tenavu.duration_ms` from it and forget it. At most 10,000 starts SHALL be held; a new one drops the eldest, with one warning. An end without a start SHALL write no duration.

#### Scenario: Measured flow
- **WHEN** a flow logs `server.start`, waits 200 ms and logs `server.end` in its error handler
- **THEN** `server.end` has a duration of at least 200 and `server.start` has none

#### Scenario: Overlapping requests
- **WHEN** a slow and a fast request of the same flow overlap
- **THEN** each `server.end` carries its own duration

#### Scenario: End without start
- **WHEN** a flow logs `server.end` without a `server.start`
- **THEN** the event has no `tenavu.duration_ms` and no warning is written

#### Scenario: Full map
- **WHEN** 10,001 starts are recorded with no end
- **THEN** the first start's end has no duration and one warning says the map is full

### Requirement: Error point
On `error` the operation SHALL add, from `error`: `error.type`; `exception.message`, the description masked and then cut to 500 characters ending in `...`; `code.file.path`, `code.line.number` and `tenavu.component.path` from the failing component. Without an error it SHALL add none of them.

#### Scenario: Timeout
- **WHEN** an error handler of `HTTP:TIMEOUT` raised at `payments.xml` line 25 logs `error`
- **THEN** the event holds `HTTP:TIMEOUT`, the masked description, `payments.xml`, `25` and the processor's path

#### Scenario: Secret and long description
- **WHEN** the description holds a bearer token, and in another error is 2,000 characters long
- **THEN** no line holds the token, and the second `exception.message` is 503 characters long

#### Scenario: No error
- **WHEN** `error` is logged outside an error handler
- **THEN** the event has none of the five fields and is valid

### Requirement: DEBUG details
When `tenavu.logger` is enabled for DEBUG the operation SHALL also add: the allowed request headers on `server.start` and `url.query` with floor-name parameters set to `REDACTED`; `tenavu.payload` on `server.*` and `consumer.*` as `log-operation` states; `exception.stacktrace` on `error`. Otherwise it SHALL read none of them.

#### Scenario: Request details
- **WHEN** a request with `Accept: application/json`, `Authorization` and query `token=abc&q=1` logs `server.start` at DEBUG
- **THEN** the event holds `http.request.header.accept`, no authorization header and `url.query` `token=REDACTED&q=1`

#### Scenario: Stack trace
- **WHEN** `error` is logged at DEBUG
- **THEN** the event holds a masked `exception.stacktrace`

#### Scenario: INFO reads nothing more
- **WHEN** `server.start` is logged at INFO with a payload that throws when read
- **THEN** the event has no header, query or payload and no warning is written

### Requirement: Header allow-list
The property `tenavu.log.headers` SHALL list the headers DEBUG adds, comma-separated and compared without case; default `content-type,accept,user-agent,x-correlation-id`. A value with an empty entry or a character a header name cannot hold SHALL fail the deployment, naming the property.

#### Scenario: Own list
- **WHEN** the property is `X-Request-Id` and a request carries `x-request-id: 7`
- **THEN** the DEBUG `server.start` holds `http.request.header.x-request-id` `["7"]` and no `accept`

#### Scenario: Wrong list
- **WHEN** the property is `accept,,user agent`
- **THEN** the deployment fails naming `tenavu.log.headers`

### Requirement: The connector's fields
A field that a trace point fills SHALL be the connector's: an entry of `attributes` with the same key SHALL be left out of that event with the warning of `log-operation`. `outcome`, when given, SHALL win over the computed one. A trace point SHALL fill only its own row.

#### Scenario: Caller sends a status
- **WHEN** `server.end` has status `200` and `attributes` holds `http.response.status_code` `500`
- **THEN** the event holds `200` and a warning names the rule

#### Scenario: Internal step
- **WHEN** `internal` is logged in an HTTP flow
- **THEN** the event has no `http.*`, `tenavu.client.id` or duration field

### Requirement: Context never fails the flow
A failure while reading any context SHALL leave that field out, warn once per element, field and rule without the value, and SHALL NOT raise an error, skip the write or change the Mule message.

#### Scenario: Getter throws
- **WHEN** the attributes object throws from `getHeaders`
- **THEN** the event is written without `tenavu.client.id`, one warning names the field, and the flow continues
