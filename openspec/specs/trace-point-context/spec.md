# trace-point-context Specification

## Purpose
What each trace point of `log` and `log-json` fills by itself from the Mule event (contract §1 "Trace points", "Durations", "Outcome"), what DEBUG adds, and how little it reads to do so.

## Requirements

### Requirement: Server start
On `server.start` the operation SHALL add, when held: `http.request.method`, `http.route` (the listener path) and `tenavu.client.id` (header `client_id`) from `messageAttributes`; `http.request.body.size` from the byte length of `payload` or else the `Content-Length` header; `tenavu.media_type` from the media type of `payload` as contract §1 states (a wildcard is left out). It SHALL NOT read the payload.

#### Scenario: HTTP request
- **WHEN** a flow with an HTTP listener on `/api/payments` receives a 412-byte JSON POST with header `client_id: abc` and logs `server.start`
- **THEN** the event holds `POST`, `/api/payments`, `abc`, `412` and `application/json`, and the next processor reads the whole body

#### Scenario: Nothing to take
- **WHEN** the request has no `client_id` and a chunked body of unknown length
- **THEN** the event has no `tenavu.client.id` and no `http.request.body.size`

#### Scenario: Unknown media type
- **WHEN** `payload` is a Java string set by `set-payload` with no media type (`*/*`) and `server.start` is logged
- **THEN** the event has no `tenavu.media_type`

#### Scenario: Not an HTTP flow
- **WHEN** `server.start` is logged in a flow whose attributes are not HTTP request attributes
- **THEN** the event has no `http.*` field and is valid

### Requirement: Server end
On `server.end` the operation SHALL add `http.response.status_code` from `status` when it is an integer from 100 to 599 or a string of three digits in that range, `http.response.body.size` from the byte length of `payload` alone (no header), `tenavu.media_type` from `payload`, the flow duration, and `tenavu.outcome` by the order of contract §1 "Outcome" when `outcome` is not given or is rejected. A `status` it cannot use SHALL be left out with a warning.

#### Scenario: Created
- **WHEN** the flow sets `vars.httpStatus` to `201` and logs `server.end`
- **THEN** the event holds `201` and `success`

#### Scenario: Not found and failure
- **WHEN** `server.end` is logged with status `404`, and in another flow in an error handler with status `504`
- **THEN** the outcomes are `not_found` and `failure`

#### Scenario: Handled not found and handled success
- **WHEN** `server.end` is logged in an error handler with status `404`, and in another with status `200`
- **THEN** the outcomes are `not_found` and `success`

#### Scenario: Application outcome
- **WHEN** `server.end` is logged with `outcome` `declined` and status `402`
- **THEN** `tenavu.outcome` is `declined`

#### Scenario: Rejected application outcome
- **WHEN** `server.end` is logged with `outcome` `Not Ok` and status `200`
- **THEN** `tenavu.outcome` is `success` and a warning names `outcome`

#### Scenario: Response of unknown length
- **WHEN** the request had `Content-Length: 412` and the response payload's length is not known when `server.end` is logged
- **THEN** the event has no `http.response.body.size`

#### Scenario: Unusable status
- **WHEN** `status` is `abc`, or no status is set and no error is present
- **THEN** the event has no `http.response.status_code`, the outcome is `success`, and the first case warns naming `status`

### Requirement: Consumer start
On `consumer.start` the operation SHALL add `tenavu.trigger`, and `messaging.system.name` for a messaging source, from the source of its flow as design.md lists, read once per flow; `tenavu.media_type`, and `messaging.message.body.size` for a messaging source, from `payload` without reading it; for a VM listener, `messaging.destination.name` from `getQueueName()` of `messageAttributes`.

#### Scenario: Scheduler
- **WHEN** a flow started by a scheduler logs `consumer.start`
- **THEN** `tenavu.trigger` is `timer` and there is no `messaging.*` field

#### Scenario: VM listener
- **WHEN** a flow started by a VM listener with a 3-byte text message logs `consumer.start`
- **THEN** the event holds `messaging`, `vm`, the queue name, `text/plain` and `3`

#### Scenario: No source
- **WHEN** `consumer.start` is logged in a flow reached only by `flow-ref`
- **THEN** `tenavu.trigger` is `other`

### Requirement: Consumer end
On `consumer.end` the operation SHALL add the flow duration and, when `outcome` is not given, `tenavu.outcome`: `failure` when `error` holds an error, `success` otherwise.

#### Scenario: Handled error
- **WHEN** `consumer.end` is logged in an error handler
- **THEN** the outcome is `failure`

### Requirement: Flow duration
`server.start` and `consumer.start` SHALL record a start under the Mule event id, replacing one the event already has, and `server.end` or `consumer.end` SHALL take and forget the start of its id or, without one, of its nearest parent id (a flow reached by `flow-ref`, design.md) and write `tenavu.duration_ms` from it; both whatever `level` is. At most 10,000 starts SHALL be held; a new one drops the eldest, and only the first drop warns. An end with no such start SHALL write no duration.

#### Scenario: Measured flow
- **WHEN** a flow logs `server.start`, waits 200 ms and logs `server.end` in its error handler
- **THEN** `server.end` has a duration of at least 200 and `server.start` has none

#### Scenario: Second start
- **WHEN** a flow logs `server.start`, waits 200 ms, logs `server.start` again and then `server.end`
- **THEN** the duration is below 200

#### Scenario: Disabled end
- **WHEN** `server.start` is logged at `INFO` and `server.end` at `DEBUG` with the logger at `INFO`
- **THEN** no start is left in the map

#### Scenario: Referenced flow
- **WHEN** a flow logs `server.start` and then calls by `flow-ref` a flow that logs `server.end`
- **THEN** that `server.end` has the caller's duration

#### Scenario: Start in a referenced flow
- **WHEN** a flow reached by `flow-ref` logs `server.start` and its caller then logs `server.end`
- **THEN** that `server.end` has no duration

#### Scenario: Overlapping requests
- **WHEN** a slow and a fast request of the same flow overlap
- **THEN** each `server.end` carries its own duration

#### Scenario: End without start
- **WHEN** a flow logs `server.end` without a `server.start`
- **THEN** the event has no `tenavu.duration_ms` and no warning is written

#### Scenario: Full map
- **WHEN** 10,002 starts are recorded with no end
- **THEN** the ends of the first two have no duration and one warning in all says the map is full

### Requirement: Error point
On `error` the operation SHALL add, from `error`: `error.type`; `exception.message` as contract §1 "The fields" states, left out for the types it names; `tenavu.component.path` from the failing component it names, and `code.file.path` and `code.line.number` from that component's location (design.md). A failing component it cannot read or find SHALL leave those three out, without a warning. Without an error it SHALL add none of them.

#### Scenario: Timeout
- **WHEN** an error handler of `HTTP:TIMEOUT` raised at `payments.xml` line 25 logs `error`
- **THEN** the event holds `HTTP:TIMEOUT`, the masked description, `payments.xml`, `25` and the processor's path

#### Scenario: Secret and long description
- **WHEN** the description holds a bearer token, and in another error is 2,000 characters long
- **THEN** no line holds the token, and the second `exception.message` is 503 code points long, ending in `...`

#### Scenario: Unknown failing component
- **WHEN** the error names no failing component, or one the configuration does not hold
- **THEN** the event has `error.type` and `exception.message`, none of the three location fields and no warning

#### Scenario: No error
- **WHEN** `error` is logged outside an error handler
- **THEN** the event has none of the five fields and is valid

#### Scenario: Database error
- **WHEN** an error handler of `DB:QUERY_EXECUTION` logs `error`
- **THEN** the event holds `DB:QUERY_EXECUTION` and no `exception.message`

#### Scenario: SOAP fault
- **WHEN** an error handler of `WSC:SOAP_FAULT` logs `error`
- **THEN** the event holds `WSC:SOAP_FAULT` and no `exception.message`

### Requirement: DEBUG details
On an event written at DEBUG or TRACE the operation SHALL also add, as contract §1 "DEBUG" and "Query" state: on `server.start` the listed request headers and `url.query`; `tenavu.payload` on `server.*` and `consumer.*` as `log-operation` states; `exception.stacktrace` on `error`, except for the types contract §1 "DEBUG" names. For an event at INFO or above it SHALL read none of them, whatever the logger's level.

#### Scenario: Request details
- **WHEN** a request with `Accept: application/json`, `Authorization` and query `token=abc&q=1` logs `server.start` with `level` `DEBUG` and the logger at DEBUG
- **THEN** the event holds `http.request.header.accept`, no authorization header, `url.query` `token=REDACTED&q=1` and `url.query` in `tenavu.masked_fields`

#### Scenario: Stack trace
- **WHEN** `error` is logged with `level` `DEBUG` and the logger at DEBUG
- **THEN** the event holds a masked `exception.stacktrace`

#### Scenario: Stack trace at ERROR
- **WHEN** `error` is logged with `level` `ERROR` and the logger at DEBUG
- **THEN** the event has no `exception.stacktrace` and the stack trace is not built

#### Scenario: INFO reads nothing more
- **WHEN** `server.start` is logged at `INFO`, the logger at DEBUG, with a payload that throws when read
- **THEN** the event has no header, query or payload and no warning is written

#### Scenario: Stack trace of a database error
- **WHEN** an error handler of `DB:QUERY_EXECUTION` logs `error` with `level` `DEBUG` and the logger at DEBUG
- **THEN** the event has no `exception.stacktrace`

#### Scenario: Stack trace of a SOAP fault
- **WHEN** an error handler of `WSC:SOAP_FAULT` logs `error` with `level` `DEBUG` and the logger at DEBUG
- **THEN** the event has no `exception.stacktrace` and no line of `tenavu.logger` or `com.tenavu.logger` holds the fault's reason or detail

### Requirement: Header allow-list
The property `tenavu.log.headers` SHALL list the headers DEBUG adds, as contract §1 "DEBUG" states, with its default. A value with an empty entry or a character other than letters, digits, `-` and `_` SHALL fail the deployment, naming the property.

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

### Requirement: Call points belong to the scope
`log` and `log-json` SHALL leave `client.start`, `client.end` and `producer.send` out of `tenavu.trace_point`, with a warning that names `log-request`, and SHALL fill nothing of their rows.

#### Scenario: Call point outside the scope
- **WHEN** `log` is given `tracePoint` `client.end`
- **THEN** the event has no `tenavu.trace_point` and no duration, and a warning names `log-request`

### Requirement: Context never fails the flow
A failure while reading any context SHALL leave that field out, warn once per element, field and rule without the value, and SHALL NOT raise an error, skip the write or change the Mule message.

#### Scenario: Getter throws
- **WHEN** the attributes object throws from `getHeaders`
- **THEN** the event is written without `tenavu.client.id`, one warning names the field, and the flow continues

### Requirement: Composite error with a child that repeats data
The `error` trace point SHALL leave out `exception.message` and `exception.stacktrace` when any child error, at any depth, is a `DB` error or `WSC:SOAP_FAULT` (contract §1 "The fields"). A child error past depth 32 SHALL count as repeating data, and an error shared by several parents SHALL be looked at once.

#### Scenario: Database error among the children
- **WHEN** an error handler of `MULE:COMPOSITE_ROUTING` with a `DB:QUERY_EXECUTION` child logs `error` at DEBUG
- **THEN** the event holds `MULE:COMPOSITE_ROUTING` and neither `exception.message` nor `exception.stacktrace`, and the line holds none of the child's text

#### Scenario: Fault two levels down
- **WHEN** the `WSC:SOAP_FAULT` child sits under another composite child
- **THEN** the event has neither field

#### Scenario: Children that repeat no data
- **WHEN** the children are `HTTP:NOT_FOUND` errors
- **THEN** the event keeps `exception.message` and, at DEBUG, `exception.stacktrace`

#### Scenario: Nested past the limit, and shared children
- **WHEN** 40 composite errors are nested over an `HTTP:NOT_FOUND`, and in another case 20 levels each list the next one twice
- **THEN** the first event has neither field, and the second is decided at once

### Requirement: A database error under another type
The `error` trace point SHALL also leave out `exception.message` and `exception.stacktrace` when, whatever the error's type, a `java.sql.SQLException` or an exception of the Database connector is among its causes or their suppressed exceptions, or a suppressed error is one whose message is left out. More than 64 exceptions, or suppressed errors that cannot be read (with a warning), SHALL count as repeating data (contract §1 lists this case as not covered; the connector is stricter).

#### Scenario: Database error after retries
- **WHEN** a `db:select` inside `until-successful` fails and the handler of `MULE:RETRY_EXHAUSTED` logs `error` at DEBUG
- **THEN** the event holds `MULE:RETRY_EXHAUSTED` and neither `exception.message` nor `exception.stacktrace`

#### Scenario: Database error the application re-typed
- **WHEN** a `db:select` with an `error-mapping` to `APP:LOOKUP` fails and the handler logs `error` at DEBUG
- **THEN** the event holds `APP:LOOKUP` and neither `exception.message` nor `exception.stacktrace`

#### Scenario: Another error after retries
- **WHEN** `until-successful` gives up on an error that is not a database's and the handler logs `error`
- **THEN** the event keeps `exception.message`

### Requirement: Problem fields
On `error`, a `problem` (JSON text or object, the body of contract section 3) SHALL add `tenavu.problem.type`, `code`, `origin`, `causes` and `causes_omitted` as section 3 "In the log" states. A member the schema rejects is left out with a warning; `causes` is judged whole and `causes_omitted` goes with it. On another trace point `problem` is ignored with a warning.

#### Scenario: Composite problem
- **WHEN** `error` is logged with a 502 problem that has `code`, `origin` and two causes, one detail holding an e-mail address
- **THEN** the event is valid, holds `type`, `code`, `origin` and both causes with the address masked

#### Scenario: Not a problem
- **WHEN** `problem` is `oops`, and in another event has 21 causes
- **THEN** the first has no `tenavu.problem.*`, the second no causes, each with a warning that holds no value

#### Scenario: Forms of the problem
- **WHEN** `problem` is the same body as a String, a JSON stream held in a variable and an object, and in another case is over 1 MiB
- **THEN** the first three give the same fields; the last is not read and warns

#### Scenario: Another trace point
- **WHEN** `internal` is logged with a `problem`
- **THEN** the event has no `tenavu.problem.*` and one warning names `problem`

### Requirement: Causes of a problem
A cause SHALL take `referenceId` and `upstreamCode` as the schema does; an `upstreamCode` a detector in effect would change SHALL be left out of its cause, not masked.

#### Scenario: Cause of a composite response
- **WHEN** a cause has `referenceId` `newContact` and `upstreamCode` `PROCESSING_HALTED`
- **THEN** the event holds both members of that cause as given and no warning

#### Scenario: Upstream code a detector would change
- **WHEN** a cause has an `upstreamCode` that the floor or a detector would change, and a `referenceId`
- **THEN** that cause keeps its other members, has no `upstreamCode` and records no masked path for it

#### Scenario: Members the schema rejects
- **WHEN** a cause has an empty `referenceId`, or an `upstreamCode` with a space or over 80 characters
- **THEN** the event has no `tenavu.problem.causes` and one warning that holds no value

### Requirement: Severity and status of a problem
On `error`, a `problem` whose `status` is from 400 to 599 SHALL set the severity, `ERROR` from 500 and `WARN` below, whatever `level` says. `http.response.status_code` SHALL be added from `status` when a `problem` is given and `status` is usable, as on `server.end`.

#### Scenario: Client and server errors
- **WHEN** problems of 404 and 504 are logged with no `level`
- **THEN** the events are `WARN` and `ERROR`

#### Scenario: Queue consumer
- **WHEN** a 500 problem is logged and `status` is null
- **THEN** the event is `ERROR` with no `http.response.status_code`

#### Scenario: Unusable status in the problem
- **WHEN** the problem has no `status`
- **THEN** `level` decides the severity

### Requirement: Upstream body
On `error` with a `problem`, the body of the called system's error response SHALL be `tenavu.upstream.body`, as section 3 "In the log" states (media types, never consuming, masking, 2000 code points, never for an error that repeats data); one over 1 MiB is left out. A retried error gives the retried error's. An error with no response status of its own, a composite too, has none.

#### Scenario: JSON error body
- **WHEN** an `http:request` gets a 500 with a JSON body holding a `password`
- **THEN** the event's `tenavu.upstream.body` is JSON text without it and `tenavu.masked_fields` has `tenavu.upstream.body`

#### Scenario: Long, binary and absent
- **WHEN** one body has 5000 characters, one is `application/octet-stream` and one call times out
- **THEN** the first is cut to 2000 and `...`, the others have no field

#### Scenario: Not repeatable
- **WHEN** the response was received with a non-repeatable stream and the handler logs `error`
- **THEN** there is no field and a later processor of the handler still reads the whole body

#### Scenario: Retried
- **WHEN** `until-successful` gives up on a 503 with a text body
- **THEN** the event holds that body

#### Scenario: Database or SOAP
- **WHEN** a composite has an HTTP route with a body and a database route, and in another case only HTTP routes
- **THEN** there is no `tenavu.upstream.body`

### Requirement: Database codes on error
On `error`, an error with an `SQLException` among its causes or suppressed errors SHALL add the codes of the first `SQLException`, as section 1 states for `db` calls, searched in the order and bound of "A database error under another type", then in child errors in route order, and SHALL NOT add its message.

#### Scenario: Duplicate key after retries
- **WHEN** an insert of a duplicate key inside `until-successful` is logged
- **THEN** the event has the SQLSTATE and no part of the row or the statement

#### Scenario: Database route of a composite
- **WHEN** an HTTP route and then a database route of a `scatter-gather` fail
- **THEN** the codes are those of the database route

#### Scenario: No SQLException
- **WHEN** the error is `DB:BAD_SQL_SYNTAX` raised by the connector itself
- **THEN** neither field is added

### Requirement: Flow name in a referenced handler
Any event of a component of a global `error-handler` or `on-error` (`log`, `log-json`, `log-request` and automatic calls) SHALL have as `tenavu.flow.name` the flow or sub-flow of the error's failing component, and none when that is unknown. It SHALL never be the handler's name.

#### Scenario: Default handler
- **WHEN** `post-orders` fails and the default error handler logs `error`
- **THEN** `tenavu.flow.name` is `post-orders`

#### Scenario: Private flow
- **WHEN** the failure is in a private flow and `on-error ref` logs it in the caller
- **THEN** it is the private flow's name

#### Scenario: Calls in a handler
- **WHEN** a global handler publishes inside a `log-request`, and in another case with automatic calls on
- **THEN** every event of the call has the failing flow's name

#### Scenario: Unknown component
- **WHEN** the error names no failing component
- **THEN** the event has no `tenavu.flow.name`

### Requirement: Category of a partial
On `server.end` and `consumer.end` with outcome `partial`, `failedStatuses` (default `#[vars.tenavuFailedStatuses]`, a list of statuses the failed parts answered) SHALL decide `tenavu.outcome_category` as section 1 "Outcome category" states. A given `outcomeCategory` wins; a value that is not a list, and entries `status` would not accept, are ignored with one warning without the value. It is read only for a `partial` end.

#### Scenario: Technical part
- **WHEN** `server.end` has `partial` and `failedStatuses` `[404, 503]`
- **THEN** the category is `technical`

#### Scenario: Business parts or none
- **WHEN** the statuses are `[404, "409", 700]`, or the value is `503`, not a list
- **THEN** the category is `business` and one warning names `failedStatuses` (`"409"` is a status; `700` and a non-list are not)
