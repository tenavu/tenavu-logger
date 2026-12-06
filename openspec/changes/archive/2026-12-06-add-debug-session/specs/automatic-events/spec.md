## MODIFIED Requirements

### Requirement: Never changes the flow
An automatic event SHALL NOT read the payload, change the event, the parameters or the result of anything, or fail an execution; what cannot be written SHALL be left out with a warning. The extra line of a matched debug session (`debug-session`) is the one exception to the payload: it reads what `DEBUG` adds, never consuming a stream.

#### Scenario: Writing fails
- **WHEN** reading the context of a notification or a call throws
- **THEN** the flow's result is the same and a warning is logged

#### Scenario: Payload not read
- **WHEN** automatic events are on and no debug session is on
- **THEN** no automatic event reads the payload
