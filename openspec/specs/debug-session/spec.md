# debug-session Specification

## Purpose
The detail of `DEBUG` for one request, for a limited time (contract section 1, "Debug session").

## Requirements

### Requirement: Turning it on
A session SHALL be on when `tenavu.debug.client_ids`, `tenavu.debug.business_keys` or `tenavu.debug.correlation_ids` (comma-separated, trimmed, empty entries ignored, a repeat counted once) holds a value and `tenavu.debug.until` is a later instant. With no value, nothing SHALL be looked up, held or written. A deployment with a session on SHALL log one warning saying so, with the count of values and the `until`, never the values.

#### Scenario: Not set
- **WHEN** none of the three has a value
- **THEN** no event differs and nothing is looked up

#### Scenario: Until alone
- **WHEN** only a valid `tenavu.debug.until` is set
- **THEN** the session is off and the deployment succeeds

### Requirement: Limits
Values with no `until`, an `until` that does not follow the contract's grammar (`YYYY-MM-DDThh:mm:ss`, an optional fraction of 1 to 9 digits, `Z` or `±hh:mm` up to 18:00) or is over 24 hours ahead, or more than 10 values SHALL stop the deployment; a past `until` with a value SHALL leave the session off with one warning. No warning SHALL hold a value.

#### Scenario: Missing expiry
- **WHEN** a value has no `until`
- **THEN** the deployment fails, naming the property

#### Scenario: Too far
- **WHEN** `until` is 25 hours ahead
- **THEN** the deployment fails

#### Scenario: Past expiry
- **WHEN** the application restarts after `until`
- **THEN** it deploys, warns once and writes no extra line

#### Scenario: Too many values
- **WHEN** the lists hold 11 values
- **THEN** the deployment fails

#### Scenario: Expires while running
- **WHEN** `until` passes
- **THEN** no further extra line is written

#### Scenario: Values never in a warning
- **WHEN** a session is on and a warning is logged
- **THEN** no configured value is in its text

### Requirement: The debug category
The extra line SHALL go to `tenavu.logger.debug` and be written only when that logger has `DEBUG` enabled, asked before anything is read, matched or counted. A deployment with a session on and the category without DEBUG enabled (`OFF`, `FATAL`, `ERROR`, `WARN` or `INFO`) SHALL warn once; `TRACE` enables DEBUG and does not warn.

#### Scenario: Category off
- **WHEN** a session is on and `tenavu.logger.debug` is at `INFO`
- **THEN** no extra line is written, nothing is read for it, no line is counted, and one warning was logged

#### Scenario: Category on
- **WHEN** the category is at `DEBUG` and a request matches
- **THEN** the extra line has `severity_text` `DEBUG` and is written at log4j `DEBUG`

### Requirement: What is compared
The `client_id` SHALL be compared as the header holds it, before the data policy; a `client_id` header sent more than once SHALL give no match by client. The business key SHALL match as the event carries it or would carry it; a key the policy leaves out does not match.

#### Scenario: Repeated client id
- **WHEN** a request sends the configured `client_id` header twice
- **THEN** it does not match by client

### Requirement: Matching
An execution SHALL match when its correlation id, the `tenavu.business.key` its events carry, or the `tenavu.client.id` read at its `server.start` equals a configured value exactly. The `client_id` SHALL be read at the start whether or not the start is written, and for an automatic start also while it is held, but only while the category `tenavu.logger.debug` has DEBUG enabled; a request that started before that is not marked. A match holds from that event on, carried like the business key.

#### Scenario: Business key
- **WHEN** the start is given the key `ORDER-8841`, which is configured
- **THEN** that event and the later ones have an extra line

#### Scenario: Correlation id
- **WHEN** a request arrives with a configured correlation id
- **THEN** every event of it has an extra line

#### Scenario: Caller-sent correlation id
- **WHEN** a caller at the `experience` layer sends a configured correlation id
- **THEN** its request has extra lines, within the cap

#### Scenario: Client id
- **WHEN** a request has a configured `client_id` header and a `server.start`
- **THEN** the events from the start on have an extra line

#### Scenario: Client id below the level
- **WHEN** the `server.start` is not written because its category is at `WARN`, with DEBUG enabled on `tenavu.logger.debug`
- **THEN** the match still holds

#### Scenario: No start
- **WHEN** a configured `client_id` sends a request to a flow with no `server.start`
- **THEN** there is no extra line

#### Scenario: Later match
- **WHEN** the start is given the key after two events
- **THEN** those two have no extra line

#### Scenario: Referenced flow
- **WHEN** a flow reached by `flow-ref` takes a configured key
- **THEN** its events and the later events of its callees have extra lines, and its caller's, as with the key itself, need not

#### Scenario: Async
- **WHEN** an `async` block runs in a matched execution
- **THEN** its events have extra lines

#### Scenario: Evicted
- **WHEN** the mark of a running execution is evicted
- **THEN** its later events have no extra line and nothing fails

#### Scenario: Other request
- **WHEN** a request matches no value
- **THEN** its events are as without a session

### Requirement: The extra line
For each event of a matched execution, a connector SHALL write one more event: the same trace point and fields, severity `DEBUG`, what `DEBUG` adds at that trace point, and `tenavu.debug_session` `true`, with no `tenavu.summary`. It SHALL be written whether or not the original is, SHALL take, record and release nothing, and SHALL NOT be returned or put in a target by `log-to-target`.

#### Scenario: Below the level
- **WHEN** a matched execution logs an event at `INFO` and `tenavu.logger.server` is at `WARN`
- **THEN** the extra line is written

#### Scenario: Summary and duration unchanged
- **WHEN** a matched execution has a start, a stage, a call and an end
- **THEN** the end's duration and summary are those of an unmatched one, and the extra lines carry the original's duration and no summary

#### Scenario: Log to target
- **WHEN** `log-to-target` runs in a matched execution
- **THEN** the target holds the original event only

### Requirement: Automatic events
An automatic event of a matched execution SHALL have the extras of its trace point as a written one: `server.start` the headers and `url.query`, read when the start is handled, also while it is held; `client.end` of `http` the response headers; the payload as the contract says, on `client.start` only when the sent parameter is `#[payload]`. It SHALL have no stack trace.

#### Scenario: Automatic start
- **WHEN** a request with the header `accept` matches and `tenavu.log.headers` lists it
- **THEN** the automatic `server.start` extra line has `http.request.header.accept`

#### Scenario: Held start
- **WHEN** an APIkit flow's automatic start is held and replaced by a hand-written one
- **THEN** the match made at the held start still holds

### Requirement: No empty line
No extra line SHALL be written for an original written at `DEBUG` or `TRACE`, or when `DEBUG` would add no field.

#### Scenario: Already at DEBUG
- **WHEN** the event is at `DEBUG` and its logger writes it
- **THEN** there is one line only

#### Scenario: Nothing to add
- **WHEN** an automatic `server.end` has no payload to add
- **THEN** there is no extra line

### Requirement: Payload of a call
The payload of an extra line of `client.start` or `client.end` SHALL be written only when `tenavu.connector` is present and is not `db`. An extra line of a `client.end` with an `error.type` SHALL carry no payload.

#### Scenario: Payload of a db call
- **WHEN** a matched execution calls `db:select` and `tenavu.payload.enabled` is `true`
- **THEN** neither extra line of the call carries `tenavu.payload`

#### Scenario: Unknown connector
- **WHEN** a scope wraps a `flow-ref` whose flow calls `db:select`, so `tenavu.connector` is absent
- **THEN** the extra lines of `client.start` and `client.end` carry no payload

#### Scenario: Failed call
- **WHEN** a matched `http:request` fails with `HTTP:NOT_FOUND`
- **THEN** the extra line of its `client.end` has the response headers and no payload

### Requirement: Payload parameter of an automatic start
The extra line of an automatic `client.start` SHALL carry the payload only when the sending parameter of that operation (`http:request` `body`, `wsc:consume` message body, `jms:publish-consume` message body, `vm:publish-consume`, `file:write` and `sftp:write` `content`) is the literal `#[payload]` as the configuration gives it, not when it is unset or has that default.

#### Scenario: Payload parameter
- **WHEN** an `http:request` has no `body` written, or `body` is `#[ payload ]`
- **THEN** its automatic `client.start` extra line has no payload; with `body="#[payload]"` it has

### Requirement: Data
The extra line SHALL be masked and sized as any `DEBUG` event; `tenavu.payload` SHALL need `tenavu.payload.enabled=true`, be the first field dropped for size, and never be read by consuming a stream. No event of severity `INFO` or above SHALL gain a field.

#### Scenario: Payload off
- **WHEN** `tenavu.payload.enabled` is not `true`
- **THEN** the extra line has headers and no payload

#### Scenario: Floor holds
- **WHEN** the payload holds a card number and the headers `authorization`
- **THEN** the number is masked and the header is absent

#### Scenario: Payload over the limit
- **WHEN** the payload is larger than the event can hold
- **THEN** the extra line has the rest and `tenavu.truncated`

### Requirement: Line cap
Each configured value SHALL have at most 1,000 extra lines in a running instance. A line SHALL count for each matched value below its cap and be written if at least one is; it SHALL be refused only when every matched value is stopped. The warning SHALL come at the first match of a value already at its cap, one per value, naming the property and never the value.

#### Scenario: Line cap
- **WHEN** the 1,001st line of a value would be written and no other matched value is below its cap
- **THEN** it is not, and one warning was logged

#### Scenario: One value stopped
- **WHEN** an event matches a value at its cap and another below it
- **THEN** the line is written and counted for the second only

### Requirement: What counts
A line counts when handed to `tenavu.logger.debug` after the gate and the cap passed; a line a filter drops later still counts. A held line SHALL be asked for the gate and the cap when its start is handled and again when it is written, and dropped if the session ended or the category lost DEBUG by then.

#### Scenario: Held line after expiry
- **WHEN** a start is held and `until` passes before it is written
- **THEN** its extra line is not written

#### Scenario: Busy value
- **WHEN** one value reaches its cap
- **THEN** a request of another value still has extra lines

### Requirement: Never fails the flow
A failure while matching or writing the extra line SHALL leave it out with a warning naming only the failure's class, and SHALL NOT change the original or the flow.

#### Scenario: Reading fails
- **WHEN** reading a header throws
- **THEN** the flow's result and the original event are unchanged
