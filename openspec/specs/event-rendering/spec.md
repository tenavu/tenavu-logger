# event-rendering Specification

## Purpose
How tenavu-logger writes the finished event to the log: one line of its JSON, as contract §1 "One line of JSON" states, with the log4j2 thread context left as the runtime set it.

## Requirements

### Requirement: One JSON line
The extension SHALL write every event to `tenavu.logger` or a child of it as one line of its JSON, as contract §1 "One line of JSON" states, and SHALL NOT put, change or remove any entry of the log4j2 thread context. A failure of the appender SHALL be warned about and SHALL NOT reach the flow.

#### Scenario: Runtime's entries
- **WHEN** the thread context holds `correlationId` before an event is written and another line is logged after it
- **THEN** the appender of the event and of the later line both see `correlationId` and no field of the event in the thread context

#### Scenario: Appender fails
- **WHEN** the appender throws while the line is written
- **THEN** the flow continues and one warning names the failure
