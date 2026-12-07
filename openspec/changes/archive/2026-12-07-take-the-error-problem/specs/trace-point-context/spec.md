## ADDED Requirements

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
