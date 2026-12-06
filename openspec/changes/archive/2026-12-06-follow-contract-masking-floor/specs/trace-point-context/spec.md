## ADDED Requirements

### Requirement: Composite error with a child that repeats data
The `error` trace point SHALL leave out `exception.message` and `exception.stacktrace` when any child error, at any depth, is a `DB` error or `WSC:SOAP_FAULT` (contract §1 "The fields"). A child error past depth 32 SHALL count as repeating data, and an error shared by several parents SHALL be looked at once.

#### Scenario: Database error among the children
- **WHEN** an error handler of `MULE:COMPOSITE_ROUTING` with a `DB:QUERY_EXECUTION` child logs `error` at DEBUG
- **THEN** the event holds `MULE:COMPOSITE_ROUTING` and neither `exception.message` nor `exception.stacktrace`, and the line holds none of the child's text

#### Scenario: Fault two levels down
- **WHEN** the `WSC:SOAP_FAULT` child sits under another composite child
- **THEN** the event has neither field

#### Scenario: Children that repeat no data
- **WHEN** the children are `HTTP:NOT_FOUND` errors
- **THEN** the event keeps `exception.message` and, at DEBUG, `exception.stacktrace`

#### Scenario: Nested past the limit, and shared children
- **WHEN** 40 composite errors are nested over an `HTTP:NOT_FOUND`, and in another case 20 levels each list the next one twice
- **THEN** the first event has neither field, and the second is decided at once
