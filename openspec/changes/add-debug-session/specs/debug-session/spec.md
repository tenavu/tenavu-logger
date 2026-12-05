## Purpose

The detail of `DEBUG` for one request, for a limited time (contract section 1, "Debug session").

## ADDED Requirements

### Requirement: Turning it on
A session SHALL be on when `tenavu.debug.client_ids`, `tenavu.debug.business_keys` or `tenavu.debug.correlation_ids` (comma-separated, trimmed) holds a value and `tenavu.debug.until` is a later instant. With no value, nothing SHALL be looked up, held or written.

#### Scenario: Not set
- **WHEN** none of the three has a value
- **THEN** no event differs

### Requirement: Limits
Values with no `tenavu.debug.until`, an `until` that is not an instant with `Z` or an offset or is over 24 hours ahead, or more than 10 values in all SHALL stop the deployment; a past `until` SHALL leave the session off with one warning. No warning SHALL repeat a value.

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

### Requirement: Matching
An execution SHALL match when its correlation id, its business key as written, or the `tenavu.client.id` of its `server.start` equals a configured value exactly. A match holds from that event on, for the whole execution, private flows, routes and `async` blocks included.

#### Scenario: Business key
- **WHEN** the start is given the key `ORDER-8841`, which is configured
- **THEN** that event and the later ones have an extra line

#### Scenario: Correlation id
- **WHEN** a request arrives with a configured correlation id
- **THEN** every event of it has an extra line

#### Scenario: Client id
- **WHEN** a request has a configured `client_id` header and an automatic or written `server.start`
- **THEN** the events from the start on have an extra line

#### Scenario: No start
- **WHEN** a configured `client_id` sends a request to a flow with no `server.start`
- **THEN** there is no extra line

#### Scenario: Later match
- **WHEN** the key is given at the third event
- **THEN** the first two have no extra line

#### Scenario: Other request
- **WHEN** a request matches no value
- **THEN** its events are as without a session

### Requirement: The extra line
For each event of a matched execution, a connector SHALL write one more event: the same trace point and fields, severity `DEBUG`, what `DEBUG` adds at that trace point, and `tenavu.debug_session` `true`, with no `tenavu.summary`. It SHALL be written whatever the original's level and whether or not the original is enabled, to `tenavu.logger.debug` at log4j `INFO`. The original SHALL NOT change.

#### Scenario: Below the level
- **WHEN** a matched execution logs an event at `DEBUG` and the logger is at `INFO`
- **THEN** the extra line is written

#### Scenario: Automatic events
- **WHEN** only automatic events are on
- **THEN** the matched execution's flow and call events have extra lines with headers

### Requirement: No empty line
No extra line SHALL be written for an original that is written at `DEBUG` or `TRACE`, or when `DEBUG` would add no field.

#### Scenario: Already at DEBUG
- **WHEN** the event is at `DEBUG` and its logger writes it
- **THEN** there is one line only

#### Scenario: Nothing to add
- **WHEN** an `internal` event of a matched execution has nothing `DEBUG` adds
- **THEN** there is no extra line

### Requirement: Data
The extra line SHALL be masked and sized as any `DEBUG` event; `tenavu.payload` SHALL need `tenavu.payload.enabled=true` and be read only when reading does not consume it. No line at `INFO` severity or above SHALL gain a field.

#### Scenario: Payload off
- **WHEN** `tenavu.payload.enabled` is not `true`
- **THEN** the extra line has headers and no payload

#### Scenario: Floor holds
- **WHEN** the payload holds a card number and the headers `authorization`
- **THEN** the number is masked and the header is absent

### Requirement: Line cap
A deployment SHALL write at most 10,000 extra lines; at the cap the session SHALL stop with one warning.

#### Scenario: Line cap
- **WHEN** the 10,001st extra line would be written
- **THEN** it is not, and one warning was logged

### Requirement: Never fails the flow
A failure while matching or writing the extra line SHALL leave it out with a warning naming only the failure's class, and SHALL NOT change the original or the flow.

#### Scenario: Reading fails
- **WHEN** reading a header throws
- **THEN** the flow's result and the original event are unchanged
