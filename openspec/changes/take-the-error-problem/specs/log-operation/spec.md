## ADDED Requirements

### Requirement: Error and partial parameters
`log` and `log-json` SHALL also have the optional `problem` (any type, no default) and `failedStatuses` (any type, default `#[vars.tenavuFailedStatuses]`), both accepting expressions. The scope SHALL have neither.

#### Scenario: In the schema
- **WHEN** the extension is built
- **THEN** both operations have the two parameters, not required, and `log-request` does not

#### Scenario: Not given
- **WHEN** an `error` is logged without `problem` and the variable is unset
- **THEN** the event is as before this change

### Requirement: Size of the error fields
An event over the size limit SHALL drop `tenavu.upstream.body` and then `tenavu.problem.causes` after `exception.stacktrace` and before the summary, as section 1 "Size" orders; dropped causes are counted in `tenavu.problem.causes_omitted`.

#### Scenario: Large body and causes
- **WHEN** 20 long causes and a long body pass the limit
- **THEN** the body goes first, then the causes, `causes_omitted` says 20 and `tenavu.truncated` is `true`
