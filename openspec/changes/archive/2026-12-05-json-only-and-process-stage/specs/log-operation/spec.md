## ADDED Requirements

### Requirement: Process stage
`processStage` of `log`, `log-to-target` and `log-request` SHALL be written as `tenavu.process.stage` in the form contract §1 "Process stage" states, normalised after masking, as the contract's `process_stage` vectors pin it. A non-empty value that is empty after normalising SHALL be left out with a warning naming `processStage`; an empty value adds no field, as for any optional parameter.

#### Scenario: Upper case
- **WHEN** `log` runs with `processStage` `CARD_AUTHORISATION`
- **THEN** the event holds `tenavu.process.stage` `card_authorisation`

#### Scenario: Masked stage
- **WHEN** `processStage` is an e-mail address
- **THEN** the event holds `tenavu.process.stage` `redacted` and `tenavu.masked_fields` names `tenavu.process.stage`

#### Scenario: Nothing left
- **WHEN** `processStage` is `--`
- **THEN** the event has no `tenavu.process.stage` and one warning names `processStage`

#### Scenario: Scope
- **WHEN** `log-request` runs with `processStage` `Card Authorisation`
- **THEN** its `client.start` and `client.end` hold `tenavu.process.stage` `card_authorisation`

### Requirement: Event size on the JSON
The event SHALL be limited as contract §1 "Size" states, with its default limit, measured on the event's JSON in UTF-8. `tenavu.masked_fields` SHALL keep the paths of what was dropped.

#### Scenario: Large content
- **WHEN** `content` makes the event larger than the limit
- **THEN** the event has no `tenavu.content` and `tenavu.truncated` is `true`

#### Scenario: Large message
- **WHEN** the message alone is over the limit
- **THEN** the event is written whole with `tenavu.truncated` `true`

## MODIFIED Requirements

### Requirement: Optional event fields
`eventName` SHALL set `otel.event.name`, `tracePoint` `tenavu.trace_point` (one of the contract's values, as `trace-point-context` limits them), `processStage` `tenavu.process.stage`, normalised as "Process stage" states before the schema checks it, and `outcome` `tenavu.outcome`. A value the schema rejects after masking, an old trace point and the event name `tenavu.audit` SHALL be left out with a warning naming the field.

#### Scenario: All set
- **WHEN** all four hold accepted values
- **THEN** the event holds the four fields

#### Scenario: Rejected values
- **WHEN** `eventName` is `tenavu.audit`, `outcome` is `Not Ok` and `tracePoint` is `START`
- **THEN** none of the three is written, warnings name each and the event is valid

#### Scenario: Masked into an invalid value
- **WHEN** `outcome` holds a card number after a letter
- **THEN** `tenavu.outcome` is left out and no line holds the number

### Requirement: Writing the event
Both operations SHALL write the event to the logger `tenavu.logger` at `level`, as the one JSON line `event-rendering` states, so the application's log configuration decides level and destination. When the level is not enabled, `log` SHALL do no masking work and write nothing; only the start map of `trace-point-context` is touched.

#### Scenario: Application log configuration
- **WHEN** the application routes `tenavu.logger` to a file at `INFO`
- **THEN** an `INFO` event is a line of that file and a `DEBUG` event is not

#### Scenario: Line breaks
- **WHEN** the message holds line breaks
- **THEN** the event is one line

#### Scenario: Nothing read when disabled
- **WHEN** `log` runs at a disabled level with `content` that cannot be read
- **THEN** nothing is written and no warning is logged

## REMOVED Requirements

### Requirement: Event size
**Reason**: Its scenario "Same drops in text" compares the two renderings; replaced by "Event size on the JSON".
**Migration**: None.
