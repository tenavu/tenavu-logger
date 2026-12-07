## MODIFIED Requirements

### Requirement: Public names
The extension SHALL be `Tenavu Logger`, prefix `tenavu-logger`, namespace `http://tenavu.com/schema/mule/tenavu-logger`, operations `log` and `log-json`, and scope `log-request`. The operations SHALL require `message`; optional strings `level`, `eventName`, `tracePoint`, `processStage`, `outcome`, `outcomeCategory`, `loggerCategory`; optional, of any type, `businessKey`, `content`, `payload`, `messageAttributes`, `error`, `status`; the optional map `attributes`.

#### Scenario: Names in the schema
- **WHEN** the extension is built
- **THEN** its XML schema has that namespace, the two operations and the scope; the operations have those parameters with `message` required; the scope `loggerCategory`, `level`, `message`, `eventName`, `processStage`, `peer`, `payload`, `messageAttributes` and `attributes`, none required; none has another besides the `target` and `targetValue` Mule adds to `log-json` and the scope

#### Scenario: The old name
- **WHEN** a flow uses `tenavu-logger:log-to-target`
- **THEN** the XML is invalid against the schema

#### Scenario: Visible parameters
- **WHEN** a flow writes only `tracePoint` and `message`
- **THEN** the XML is valid and `payload`, `messageAttributes`, `error` and `status` take their defaults

### Requirement: Returning the event
`log-json` SHALL build the same event and return it as `application/json`, also when the level is not enabled in the log. As any Mule operation that returns a value, without `target` it replaces the payload. While the settings cannot be used (connector-config) it SHALL return null.

#### Scenario: Target
- **WHEN** a flow uses `log-json` with `target`
- **THEN** the variable holds the event written to the log and the payload is unchanged

#### Scenario: No target
- **WHEN** a flow uses `log-json` without `target`
- **THEN** the payload is the event

#### Scenario: Level disabled
- **WHEN** the logger is at `INFO` and `log-json` runs at `DEBUG`
- **THEN** nothing is written and the event is returned

#### Scenario: Unusable settings
- **WHEN** the element and a property differ and a flow uses `log-json` without `target`
- **THEN** the payload is null and the flow goes on

### Requirement: Policy loading
The policy SHALL be loaded at deployment, once per application, from the application's resources and those of its jars, with no `sharedLibraries`, and the log SHALL say which `tenavu/policy.yaml` was loaded or that none was found. A policy or pack that cannot load SHALL fail the deployment.

#### Scenario: Company policy from a jar
- **WHEN** the application's policy extends a policy that a dependency jar holds
- **THEN** the application deploys, the jar's rules mask and one log line names the `tenavu/policy.yaml` loaded

#### Scenario: Invalid policy
- **WHEN** the application's policy is invalid
- **THEN** the deployment fails naming the file

#### Scenario: Several operations
- **WHEN** an application with many operations that ask for `hash` without a key masks values
- **THEN** one warning about the key is logged
