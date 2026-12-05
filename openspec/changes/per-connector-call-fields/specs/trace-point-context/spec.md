## MODIFIED Requirements

### Requirement: Error point
On `error` the operation SHALL add, from `error`: `error.type`; `exception.message` as contract §1 "The fields" states, left out for the types it names; `tenavu.component.path` from the failing component it names, and `code.file.path` and `code.line.number` from that component's location (design.md). A failing component it cannot read or find SHALL leave those three out, without a warning. Without an error it SHALL add none of them.

#### Scenario: Timeout
- **WHEN** an error handler of `HTTP:TIMEOUT` raised at `payments.xml` line 25 logs `error`
- **THEN** the event holds `HTTP:TIMEOUT`, the masked description, `payments.xml`, `25` and the processor's path

#### Scenario: Secret and long description
- **WHEN** the description holds a bearer token, and in another error is 2,000 characters long
- **THEN** no line holds the token, and the second `exception.message` is 503 code points long, ending in `...`

#### Scenario: Unknown failing component
- **WHEN** the error names no failing component, or one the configuration does not hold
- **THEN** the event has `error.type` and `exception.message`, none of the three location fields and no warning

#### Scenario: No error
- **WHEN** `error` is logged outside an error handler
- **THEN** the event has none of the five fields and is valid

#### Scenario: Database error
- **WHEN** an error handler of `DB:QUERY_EXECUTION` logs `error`
- **THEN** the event holds `DB:QUERY_EXECUTION` and no `exception.message`

#### Scenario: SOAP fault
- **WHEN** an error handler of `WSC:SOAP_FAULT` logs `error`
- **THEN** the event holds `WSC:SOAP_FAULT` and no `exception.message`

### Requirement: DEBUG details
On an event written at DEBUG or TRACE the operation SHALL also add, as contract §1 "DEBUG" and "Query" state: on `server.start` the listed request headers and `url.query`; `tenavu.payload` on `server.*` and `consumer.*` as `log-operation` states; `exception.stacktrace` on `error`, except for the types contract §1 "DEBUG" names. For an event at INFO or above it SHALL read none of them, whatever the logger's level.

#### Scenario: Request details
- **WHEN** a request with `Accept: application/json`, `Authorization` and query `token=abc&q=1` logs `server.start` with `level` `DEBUG` and the logger at DEBUG
- **THEN** the event holds `http.request.header.accept`, no authorization header, `url.query` `token=REDACTED&q=1` and `url.query` in `tenavu.masked_fields`

#### Scenario: Stack trace
- **WHEN** `error` is logged with `level` `DEBUG` and the logger at DEBUG
- **THEN** the event holds a masked `exception.stacktrace`

#### Scenario: Stack trace at ERROR
- **WHEN** `error` is logged with `level` `ERROR` and the logger at DEBUG
- **THEN** the event has no `exception.stacktrace` and the stack trace is not built

#### Scenario: INFO reads nothing more
- **WHEN** `server.start` is logged at `INFO`, the logger at DEBUG, with a payload that throws when read
- **THEN** the event has no header, query or payload and no warning is written

#### Scenario: Stack trace of a database error
- **WHEN** an error handler of `DB:QUERY_EXECUTION` logs `error` with `level` `DEBUG` and the logger at DEBUG
- **THEN** the event has no `exception.stacktrace`

#### Scenario: Stack trace of a SOAP fault
- **WHEN** an error handler of `WSC:SOAP_FAULT` logs `error` with `level` `DEBUG` and the logger at DEBUG
- **THEN** the event has no `exception.stacktrace` and no line of `tenavu.logger` or `com.tenavu.logger` holds the fault's reason or detail
