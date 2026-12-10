## MODIFIED Requirements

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
