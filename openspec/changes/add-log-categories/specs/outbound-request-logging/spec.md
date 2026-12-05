## MODIFIED Requirements

### Requirement: Parameters of the scope
The scope SHALL accept `level`, `message`, `eventName`, `processStage`, `peer`, `payload` (default `#[payload]`), `messageAttributes` (default `#[attributes]`) and `attributes` and `loggerCategory`, evaluated once before the inner processors. `peer` SHALL become `server.service.name`; `messageAttributes` SHALL serve only requirement "Attributes of the call". Without `message` the bodies SHALL be `Request started`, `Request finished`, `Request failed`, or `Message sent` and `Message not sent` for a publish.

#### Scenario: Default messages
- **WHEN** no `message` is given, in a call that succeeds and in one that fails
- **THEN** the bodies are `Request started` and `Request finished`, then `Request started` and `Request failed`

#### Scenario: Caller's fields
- **WHEN** `message`, `eventName`, `processStage`, `peer` and an attribute are given and the call changes the payload they read
- **THEN** both events hold the values read before the call, `peer` as `server.service.name`

#### Scenario: Expression that fails
- **WHEN** the `message` expression fails
- **THEN** the flow gets that error, the inner processors do not run and no event is written

#### Scenario: No attributes before the call
- **WHEN** `messageAttributes` is `#[null]` and the scope wraps a `jms:consume` that receives a message
- **THEN** `client.end` holds `messaging.system.name` `jms`, and the consumed message's `messaging.destination.name` and `messaging.message.id`
