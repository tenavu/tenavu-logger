## ADDED Requirements

### Requirement: One JSON line
The extension SHALL write every event to `tenavu.logger` as one line of its JSON, as contract §1 "One line of JSON" states, and SHALL NOT put, change or remove any entry of the log4j2 thread context. A property `tenavu.log.format` SHALL have no effect. A failure of the appender SHALL be warned about and SHALL NOT reach the flow.

#### Scenario: Runtime's entries
- **WHEN** the thread context holds `correlationId` before an event is written and another line is logged after it
- **THEN** the appender of the event and of the later line both see `correlationId` and no field of the event in the thread context

#### Scenario: Pattern with the thread context
- **WHEN** an appender with `%X{tenavu.trace_point}` writes a `server.start`
- **THEN** that placeholder is empty and the message is the event's JSON

#### Scenario: Leftover property
- **WHEN** the properties hold `tenavu.log.format=text`
- **THEN** reading the properties does not fail and the application deploys

#### Scenario: Appender fails
- **WHEN** the appender throws while the line is written
- **THEN** the flow continues and one warning names the failure

## REMOVED Requirements

### Requirement: Target keeps the JSON
**Reason**: Its scenarios compare the two renderings; with one rendering the target holds the event written to the log, as log-operation "Returning the event" already states, and "Masked everywhere" covers the masking.
**Migration**: None.

### Requirement: Rendering property
**Reason**: The contract has one rendering (tenavu-contract#15, SW-329).
**Migration**: Remove `tenavu.log.format` from the application's properties; it has no effect.

### Requirement: Text line
**Reason**: The `text` rendering is removed from the contract.
**Migration**: Pretty-print a copied JSON line to read it.

### Requirement: Nested values in text
**Reason**: The `text` rendering is removed; `tenavu.content` and `tenavu.payload` are part of the JSON line.
**Migration**: None.

### Requirement: MDC in the text rendering
**Reason**: CloudHub 2.0 appends the MDC to every line, doubling it and showing `tenavu.content` at INFO; the contract forbids writing event fields to the thread context.
**Migration**: A collector parses the JSON line (the OTLP Body on Mule 4.11+) instead of reading MDC attributes.
