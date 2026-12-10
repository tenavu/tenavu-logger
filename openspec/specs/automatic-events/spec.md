# automatic-events Specification

## Purpose
The flow and call events the extension writes with no element in the application's XML, when a property turns them on (contract section 1, "Automatic events").

## Requirements

### Requirement: Off by default
Without `tenavu.trace.flows.enabled=true` or `tenavu.trace.calls.enabled=true` the extension SHALL write no automatic event and SHALL NOT require any property of an application that uses no element of it. A value of either other than `true`, `false` or empty SHALL stop the deployment, naming the property.

#### Scenario: Nothing set
- **WHEN** an application with the dependency and no property serves a request
- **THEN** no event is written and the application deploys without `tenavu.environment.name`

#### Scenario: Wrong value
- **WHEN** `tenavu.trace.flows.enabled` is `yes`
- **THEN** the deployment fails, naming the property

### Requirement: No XML needed
With a property on, automatic events SHALL be written in an application that has no element of the extension, with the environment properties and data policy loaded and checked as for the operations. The extension SHALL then write one INFO line to `com.tenavu.logger` at deployment naming what is on.

#### Scenario: Dependency only
- **WHEN** an application with only the dependency and both properties on calls an HTTP service from an HTTP flow
- **THEN** the INFO line is written at deployment, and `server.start`, `client.start`, `client.end` and `server.end` with the application's `service.name`

#### Scenario: No environment name
- **WHEN** a property is on and `tenavu.environment.name` is absent
- **THEN** the deployment fails, naming it

#### Scenario: Company policy
- **WHEN** a property is on and the policy comes from a dependency jar, with no element of the extension
- **THEN** the automatic events are masked by it

#### Scenario: Policy broken
- **WHEN** a property is on and `tenavu/policy.yaml` is invalid
- **THEN** the deployment fails

### Requirement: Flows traced
With flows on, each execution that a flow's own source starts SHALL write a start and an end: `server.*` when the source is `http:listener`, `consumer.*` otherwise. A flow with no source, one reached by `flow-ref`, and one named in `tenavu.trace.flows.exclude` SHALL write none.

#### Scenario: Called flows
- **WHEN** a traced flow and an excluded flow each call, by `flow-ref`, a private flow, a sub-flow and a flow that has a source
- **THEN** only the traced execution has a start and an end

#### Scenario: Excluded
- **WHEN** `tenavu.trace.flows.exclude` is ` health-flow, ,ping-flow`
- **THEN** neither flow writes an automatic flow event, and calls inside them are still traced

#### Scenario: Scheduler
- **WHEN** a scheduled flow runs
- **THEN** it writes `consumer.start` with `tenavu.trigger` `timer` and `consumer.end`

### Requirement: Fields of a flow event
A start and an end SHALL carry the fields the contract gives their trace point, from the event Mule notifies, with the status from `vars.httpStatus`, or, for a flow an error left, from a usable `vars.tenavuErrorStatus` first, a duration from start to end, the source flow as `tenavu.flow.name`, and the body `Flow started`, `Flow finished` or `Flow failed`.

#### Scenario: Request and answer
- **WHEN** a `POST` with a `client_id` header is answered
- **THEN** `server.start` has the method, route and client id, and `server.end` a duration, with the bodies `Flow started` and `Flow finished`

#### Scenario: No status
- **WHEN** the flow sets no `vars.httpStatus` and no error with a usable `vars.tenavuErrorStatus` left it
- **THEN** the end has no `http.response.status_code`

#### Scenario: Status of a handled error
- **WHEN** a flow's `on-error-propagate` sets `vars.tenavuErrorStatus` 404, after the flow set `vars.httpStatus` 201
- **THEN** its one `server.end` at ERROR has status 404, outcome `not_found` and category `business`

#### Scenario: Handled in a called flow
- **WHEN** a flow reached by `flow-ref` sets `vars.tenavuErrorStatus` 409 in its `on-error-propagate`, and the error leaves the traced flow, which sets no `vars.httpStatus`
- **THEN** `server.end` has status 409 and category `business`

#### Scenario: No error left
- **WHEN** a flow answers with `vars.httpStatus` 200 while `vars.tenavuErrorStatus` is 404
- **THEN** `server.end` has status 200 and outcome `success`

#### Scenario: Unusable value
- **WHEN** an error leaves a flow whose `vars.tenavuErrorStatus` is `soon` and `vars.httpStatus` 503
- **THEN** `server.end` has status 503 and category `technical`, and one warning names `tenavuErrorStatus` without its value

### Requirement: Failed execution
A flow ended with an error only when the error left it. Its one end SHALL then be at ERROR with `Flow failed`, and at INFO otherwise, also when an `on-error-continue` handled an error.

#### Scenario: Error handled
- **WHEN** an `on-error-continue` sets `vars.httpStatus` 422
- **THEN** one `server.end` at INFO has status 422, outcome `failure` and category `business`

#### Scenario: Error swallowed
- **WHEN** a consumer flow's `on-error-continue` handles an error
- **THEN** its one `consumer.end` at INFO has outcome `success`

#### Scenario: Error propagated
- **WHEN** the flow fails with `on-error-propagate` and sets neither `vars.httpStatus` nor `vars.tenavuErrorStatus`
- **THEN** one `server.end` at ERROR has outcome `failure`, category `technical` and a duration

### Requirement: State of a traced execution
An automatic start SHALL record the start and take or adopt the business key as `server.start` and `consumer.start` do, also when its logger is off, and an automatic end SHALL release both.

#### Scenario: Adopted
- **WHEN** a request carries `x-tenavu-business-key` and `tenavu.logger.server` is `WARN`
- **THEN** the flow's later events carry the key

#### Scenario: Experience layer
- **WHEN** `tenavu.api.layer` is `experience`
- **THEN** the header is not adopted

#### Scenario: Released
- **WHEN** more executions than the bounded maps hold run one after another, each taking a business key
- **THEN** no warning says a map is full and the last execution's events carry its key

### Requirement: One start
An execution that logs `server.start` or `consumer.start` with `log` or `log-json`, in its flow, a flow it calls or the APIkit implementation flow it is routed to, SHALL get no automatic start; that start's key and duration SHALL be the execution's. Every other execution SHALL get exactly one automatic start, with the time and request fields of its beginning.

#### Scenario: Start by hand
- **WHEN** a flow logs `server.start` with `businessKey` `ORD-1` and no end
- **THEN** only that start is written, and the automatic end carries `ORD-1` and a duration

#### Scenario: APIkit
- **WHEN** one resource's implementation flow logs `server.start` with a key and another's logs nothing
- **THEN** a request to each has exactly one start, and the first one's `server.end` carries the key

#### Scenario: Start in a called flow
- **WHEN** only a private flow or a sub-flow it calls logs `server.start`
- **THEN** only that start is written

### Requirement: When a held start is written
The automatic start SHALL be written at once where the execution cannot log its own, and otherwise held and written as soon as it cannot, at the latest at the end of the execution. An expression as `tracePoint`, a dynamic `flow-ref` and parameters that cannot be read count as able to log one.

#### Scenario: Router rejects
- **WHEN** the APIkit router answers 405
- **THEN** the request has one `server.start` and one `server.end`

#### Scenario: Branch not taken
- **WHEN** the flow's only hand-written start is in a `choice` branch that does not run
- **THEN** the automatic start is written at the end, with the time of the beginning

#### Scenario: Expression
- **WHEN** `tracePoint="#[vars.point]"` gives `internal`
- **THEN** the execution still gets one automatic start

### Requirement: A hand-written end
An execution that logged `server.end` or `consumer.end` with `log` or `log-json` before it ended, in its flow, a flow it called or an error handler, at any level, SHALL get no automatic end. Every other execution of the flow SHALL get one.

#### Scenario: Shared error handler
- **WHEN** a shared error handler logs `server.end` and one request succeeds and another fails into it
- **THEN** the successful one has the automatic end and the failed one only the hand-written end

#### Scenario: End in a private flow
- **WHEN** a private flow reached by `flow-ref` logs `server.end`
- **THEN** there is no automatic end

#### Scenario: Business step only
- **WHEN** a flow logs only `internal` events by hand
- **THEN** it has the automatic start and end as well

### Requirement: Calls traced
With calls on, each execution of a call operation of a listed connector SHALL write what `log-request` writes around it, with its default bodies and levels, and no `eventName`, `processStage` or application attribute. The operations and which of them are publishes are the contract's list.

#### Scenario: Call fails
- **WHEN** a traced `http:request` gets a 500
- **THEN** `client.start` at INFO and `client.end` at ERROR with status, `error.type` and a duration are written, and the flow gets the same error

#### Scenario: Publish
- **WHEN** a flow runs `vm:publish`
- **THEN** only a `producer.send` is written

#### Scenario: Retried
- **WHEN** `until-successful` makes a call twice
- **THEN** each attempt has its own events

#### Scenario: Not a call
- **WHEN** a flow runs `http:load-static-resource` or `jms:ack`
- **THEN** no event is written for it

### Requirement: Connectors traced
`tenavu.trace.calls.connectors` SHALL limit the traced calls to the connectors it lists, among `http`, `wsc`, `db`, `jms`, `anypoint-mq`, `vm`, `sftp` and `file`; empty or absent means all of them. Another name SHALL stop the deployment, naming the property.

#### Scenario: Left out
- **WHEN** it is `http` and the flow runs a `db:select`
- **THEN** the select writes no event

#### Scenario: Unknown name
- **WHEN** it is `http,salesforce`
- **THEN** the deployment fails

### Requirement: What a traced call never carries
A traced call SHALL leave out a field it does not hold, SHALL keep the contract's "What a call's fields NEVER carry", and SHALL work with an operation that has a `target`.

#### Scenario: Database error
- **WHEN** a traced insert fails with row values in the database's message
- **THEN** no line holds them

#### Scenario: File name
- **WHEN** a traced `file:read` reads `customer-jane.txt`
- **THEN** no line at INFO holds the name

#### Scenario: Target
- **WHEN** a traced `http:request` has a `target`
- **THEN** `client.end` has the status of that call and the payload is unchanged

#### Scenario: Target, status late
- **WHEN** a traced `http:request` with a `target` completes before the HTTP connector notifies its status
- **THEN** `client.end` is written once when the status arrives, with the time of that moment (possibly after later events of the flow), and `tenavu.duration_ms` is that of the call; after one second without a notification it is written without the status; the call's `tenavu.summary` entry is recorded at completion and has no status (SW-362)

### Requirement: Name of what is called
`tenavu.trace.peers.<config-ref>` SHALL give `server.service.name` of the calls that use that configuration; absent or empty, the field SHALL be left out.

#### Scenario: Named and not named
- **WHEN** `tenavu.trace.peers.Payments_HTTP` is `payments-api` and a second configuration has no name
- **THEN** only the first one's events carry `server.service.name`

### Requirement: No duplicate of log-request
A call run inside a `log-request`, written there or reached by `flow-ref` from there, SHALL write no automatic event.

#### Scenario: Inside the scope
- **WHEN** a `log-request` wraps a `flow-ref` to a private flow or sub-flow that makes the request
- **THEN** only the scope's events are written

#### Scenario: After the scope
- **WHEN** the same flow makes a request in an `async` block while the scope runs, and another after it
- **THEN** both have their automatic events

### Requirement: Never changes the flow
An automatic event SHALL NOT read the payload, change the event, the parameters or the result of anything, or fail an execution; what cannot be written SHALL be left out with a warning. The extra line of a matched debug session (`debug-session`) is the one exception to the payload: it reads what `DEBUG` adds, never consuming a stream.

#### Scenario: Writing fails
- **WHEN** reading the context of a notification or a call throws
- **THEN** the flow's result is the same and a warning is logged

#### Scenario: Payload not read
- **WHEN** automatic events are on and no debug session is on
- **THEN** no automatic event reads the payload

### Requirement: Partial on the automatic end
When `vars.tenavuOutcome` is `partial` and no error left the flow, the automatic end SHALL have outcome `partial`, with the category `vars.tenavuFailedStatuses` gives (`trace-point-context`). The comparison is exact; any other value is ignored, with a warning that does not repeat it; when an error left the flow the variable is ignored.

#### Scenario: Partial
- **WHEN** a flow answers 200 with `tenavuOutcome` `partial` and `tenavuFailedStatuses` `[500]`
- **THEN** `server.end` has `partial` and `technical`

#### Scenario: Error left the flow
- **WHEN** the flow sets `partial` and then fails
- **THEN** the end has outcome `failure`

#### Scenario: Another value
- **WHEN** `tenavuOutcome` is `done`
- **THEN** the outcome is computed from the status and one warning names the variable
