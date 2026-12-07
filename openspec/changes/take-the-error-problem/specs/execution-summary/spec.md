## MODIFIED Requirements

### Requirement: The execution's error
The summary's `error` SHALL describe the error the end was given (the `error` of a hand-written end, or the one that left the flow) or, without one, that of the last `error` event with an error that the execution logged with `log` or `log-json`, at any level. It holds `error.type`, `tenavu.component.path`, `code.file.path` and `code.line.number`; with `causes` as "An error with causes" states; what is not known is left out. It SHALL NOT hold a message, a description or a stack trace.

#### Scenario: Failed expression
- **WHEN** an expression fails in a flow with automatic events and no element of the connector
- **THEN** the end's `error` has the type and the failing processor's file and line

#### Scenario: Failed call
- **WHEN** a call fails and the flow ends with that error
- **THEN** its entry has `error.type`, and `error` has the type and the location

#### Scenario: No message
- **WHEN** the error's description quotes a URL with a token
- **THEN** no part of the description is in the summary

#### Scenario: Handled error
- **WHEN** an `on-error-continue` handles a failed call, logs nothing and the end is automatic
- **THEN** the call's entry has `error.type` and the summary has no `error`

#### Scenario: Handled and logged
- **WHEN** an `on-error-continue` logs `error`, below the level, and the end is automatic
- **THEN** the summary has `error` with that type and location

#### Scenario: Hand-written end after the handler
- **WHEN** an `on-error-continue` logs `error`, and the flow then logs another `error` with no error and `server.end`
- **THEN** the summary has the handled error

#### Scenario: Hand-written end in a handler
- **WHEN** a handler logs `server.end` with `error`
- **THEN** the summary has `error`
