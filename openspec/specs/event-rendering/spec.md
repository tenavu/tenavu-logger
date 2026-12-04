# event-rendering Specification

## Purpose
How tenavu-logger writes the finished event to the log: the `json` and `text` renderings of contract §1 "Renderings", the property that chooses them and the MDC the text rendering fills.

## Requirements

### Requirement: Rendering property
The property `tenavu.log.format` SHALL choose the rendering of every event the extension writes: `json` (the default, also when absent or empty) or `text`. Any other value SHALL fail the deployment, naming the property.

#### Scenario: Default
- **WHEN** the property is not set
- **THEN** each line written is the event's JSON, as before this change

#### Scenario: Wrong value
- **WHEN** the property is `TEXT` or `yaml`
- **THEN** the deployment fails naming `tenavu.log.format`

### Requirement: Text line
In `text` the message SHALL be the line of contract §1 "Renderings", as the contract's `vectors/rendering/text.json` pins it: the fields left out, the other keys sorted by code point, the escapes of `body`, values bare or as JSON, the full `correlation_id`.

#### Scenario: One event, two renderings
- **WHEN** the same `server.start` is written once with `json` and once with `text`
- **THEN** the text line holds every field of the JSON line except the five envelope fields and `tenavu.content`, with the same values

#### Scenario: Awkward values
- **WHEN** the body has a line break and an attribute is `a b="c"`
- **THEN** the line is one line, the body shows `\n` and the attribute is written `"a b=\"c\""`

#### Scenario: Key order
- **WHEN** an event holds `trace_id`, `http.route` and `tenavu.flow.name`
- **THEN** the line writes them as `http.route`, `tenavu.flow.name`, `trace_id`

#### Scenario: Control character
- **WHEN** the body holds a carriage return and U+2028
- **THEN** the line shows `\r` and `\u2028` and is one line

#### Scenario: Full correlation id
- **WHEN** the correlation id is 120 characters long
- **THEN** the line holds all 120

### Requirement: Nested values in text
In `text`, `tenavu.content` and `tenavu.payload` SHALL follow the line, each on its own line indented by four spaces as `content=<JSON>` and `payload=<JSON>`, only when `tenavu.logger` is enabled for DEBUG.

#### Scenario: INFO
- **WHEN** `tenavu.logger` is at INFO and an INFO event has `content`
- **THEN** the message is one line with no content

#### Scenario: DEBUG
- **WHEN** `tenavu.logger` is at DEBUG and the same event is written
- **THEN** the message has a second line `    content=` followed by the masked JSON

### Requirement: Target keeps the JSON
`log-to-target` SHALL return the event's JSON whatever `tenavu.log.format` says, and the rendering SHALL NOT change the event: masking, the size limit and its drops happen first.

#### Scenario: Text and target
- **WHEN** `tenavu.log.format` is `text` and `log-to-target` runs
- **THEN** the variable holds the JSON event and the log holds the text line of the same event

#### Scenario: Masked value
- **WHEN** `content` holds a card number and the rendering is `text` at DEBUG
- **THEN** no line holds the number

### Requirement: MDC in the text rendering
In `text` the extension SHALL put every field of the event into the log4j2 thread context while it writes the line (values as text, nested values and arrays as JSON) and then restore the thread context to what it was. In `json` it SHALL NOT touch the thread context.

#### Scenario: Fields for an appender
- **WHEN** an appender with `%X{tenavu.trace_point}` and `%X{http.request.method}` writes a `server.start` in `text`
- **THEN** its line shows `server.start` and `POST`

#### Scenario: Restored
- **WHEN** the thread context holds `correlationId` before a `text` event and another line is logged after it
- **THEN** that line's thread context holds `correlationId` and none of the event's fields

#### Scenario: Appender fails
- **WHEN** the appender throws while the line is written
- **THEN** the thread context is restored and the flow continues
