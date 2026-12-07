## MODIFIED Requirements

### Requirement: Public names
The extension SHALL be `Tenavu Logger`, prefix `tenavu-logger`, namespace `http://tenavu.com/schema/mule/tenavu-logger`, operations `log` and `log-json`, and scope `log-request`. The operations SHALL require `message`; optional strings `level`, `eventName`, `tracePoint`, `processStage`, `outcome`, `outcomeCategory`, `loggerCategory`; optional, of any type, `businessKey`, `content`, `payload`, `messageAttributes`, `error`, `status`, `problem`, `failedStatuses`; the optional map `attributes`.

#### Scenario: Names in the schema
- **WHEN** the extension is built
- **THEN** its XML schema has that namespace, the two operations and the scope; the operations have those parameters with `message` required; the scope `loggerCategory`, `level`, `message`, `eventName`, `processStage`, `peer`, `payload`, `messageAttributes` and `attributes`, none required; none has another besides the `target` and `targetValue` Mule adds to `log-json` and the scope

#### Scenario: The old name
- **WHEN** a flow uses `tenavu-logger:log-to-target`
- **THEN** the XML is invalid against the schema

#### Scenario: Visible parameters
- **WHEN** a flow writes only `tracePoint` and `message`
- **THEN** the XML is valid and `payload`, `messageAttributes`, `error` and `status` take their defaults

## ADDED Requirements

### Requirement: Error and partial defaults
`problem` SHALL have no default and `failedStatuses` SHALL default to `#[vars.tenavuFailedStatuses]`, both accepting expressions. The scope SHALL have neither.

#### Scenario: Not given
- **WHEN** an `error` is logged without `problem`
- **THEN** it has no `tenavu.problem.*` and no `tenavu.upstream.body`, and `level` and `status` act as before

### Requirement: Size of the error fields
An event over the size limit SHALL drop `tenavu.upstream.body` and then `tenavu.problem.causes` after `exception.stacktrace` and before the summary, as section 1 "Size" orders; dropped causes are counted in `tenavu.problem.causes_omitted`.

#### Scenario: Large body and causes
- **WHEN** 20 long causes and a long body pass the limit
- **THEN** the body goes first, then the causes, `causes_omitted` says 20 and `tenavu.truncated` is `true`
