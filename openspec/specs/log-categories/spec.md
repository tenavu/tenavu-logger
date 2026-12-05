# log-categories Specification

## Purpose
Which log4j2 logger under `tenavu.logger` each event is written to, so that an application sets a level for one kind of event (contract section 1, "Categories").

## Requirements

### Requirement: Logger of a trace point
Without `loggerCategory`, the extension SHALL write an event to `tenavu.logger.server`, `.consumer`, `.internal` or `.error` by its trace point, to `tenavu.logger.client.<connector>` or `.producer.<connector>` for the scope's events, and to `tenavu.logger` without a trace point or with one the event does not keep. An unknown connector SHALL give `.client` or `.producer`.

#### Scenario: By trace point
- **WHEN** a flow logs `server.start`, `internal`, an event with no trace point, and makes an `http:request` inside the scope
- **THEN** their loggers are `tenavu.logger.server`, `tenavu.logger.internal`, `tenavu.logger` and `tenavu.logger.client.http` for both call events

#### Scenario: Publish
- **WHEN** the scope wraps a `vm:publish`
- **THEN** its event goes to `tenavu.logger.producer.vm`

#### Scenario: Trace point not kept
- **WHEN** `log` is given `tracePoint` `client.end` or `START`
- **THEN** the event goes to `tenavu.logger`

#### Scenario: Unknown connector
- **WHEN** the scope wraps no connector operation
- **THEN** its events go to `tenavu.logger.client`

### Requirement: Level of the category
Whether an event is written, and whether anything read only for DEBUG or TRACE is read, SHALL be decided by the level of the logger the event goes to. `log-to-target` SHALL return the event as before when that logger is not enabled.

#### Scenario: DEBUG for one connector
- **WHEN** `tenavu.logger` is `INFO`, `tenavu.logger.client.http` is `DEBUG`, and a DEBUG HTTP call and a DEBUG DB call run inside the scope
- **THEN** only the HTTP call's events are written, with the body size and, where enabled, the payload

#### Scenario: DEBUG for the server
- **WHEN** only `tenavu.logger.server` is `DEBUG` and `server.start` and an `internal` event are logged at DEBUG
- **THEN** only `server.start` is written, with its headers and, where enabled, its payload

#### Scenario: Target below the level
- **WHEN** the event's logger is off and `log-to-target` runs
- **THEN** the target holds the event and nothing is written

#### Scenario: Root still sets all
- **WHEN** only `tenavu.logger` is set to `WARN`
- **THEN** no `INFO` event of any category is written

### Requirement: Logger category of the application
`loggerCategory` on `log`, `log-to-target` and `log-request` SHALL replace the whole suffix, for both events of the scope: `tenavu.logger.<loggerCategory>`. It SHALL NOT accept an expression, only a text or a `${property}`. The event SHALL have no field for it.

#### Scenario: Own category
- **WHEN** `loggerCategory` is `orders.payment` on an `internal` event and on a `log-request`
- **THEN** their events go to `tenavu.logger.orders.payment` and their JSON has no such field

#### Scenario: Expression
- **WHEN** a flow writes an expression in `loggerCategory`
- **THEN** the application does not deploy

### Requirement: Invalid logger category
`loggerCategory` SHALL be words of `a-z`, `0-9`, `_`, `-` joined by `.`, at most 64 characters; another value SHALL be ignored with the warning `log-operation` "Warnings" states, which does not hold it.

#### Scenario: Wrong category
- **WHEN** `loggerCategory` is `Orders Payment` or 65 characters long
- **THEN** the event goes to the logger of its trace point and a warning names `loggerCategory`
