# connector-config Specification

## Purpose
The global configuration element of the connector, where a developer sees and sets what the application needs, and the lists and examples of the operations' fields in Studio.

## ADDED Requirements

### Requirement: The configuration element
The extension SHALL give the global element `tenavu-logger:config` with the optional fields `environmentName`, `serviceVersion`, `apiLayer`, `payloadEnabled`, `summaryEnabled`, `businessKeyAdopt` and `logHeaders`. Each field SHALL take its value from the property of the same meaning (`tenavu.environment.name`, `tenavu.service.version`, `tenavu.api.layer`, `tenavu.payload.enabled`, `tenavu.summary.enabled`, `tenavu.business_key.adopt`, `tenavu.log.headers`) when the element does not set it.

#### Scenario: Element with placeholders
- **WHEN** the element sets `environmentName="${tenavu.environment.name}"` and the property is `prod`
- **THEN** every event has `deployment.environment.name` `prod`

#### Scenario: Properties only
- **WHEN** the application has no element and sets `tenavu.environment.name`
- **THEN** the events are the same as with the element

#### Scenario: No value anywhere
- **WHEN** neither the element nor the property gives `environmentName`
- **THEN** the deployment fails and the message names `environmentName` and `tenavu.environment.name`

### Requirement: Element and properties agree
When the element and a property both give a value for a field and the values differ, the deployment SHALL fail and the message SHALL name the field and both values' sources. The hash key SHALL NOT be a field of the element.

#### Scenario: Different values
- **WHEN** the element has `environmentName="test"` and `tenavu.environment.name` is `prod`
- **THEN** the deployment fails naming `environmentName`

#### Scenario: Hash key
- **WHEN** the schema of the extension is read
- **THEN** no field of the element carries the hash key

### Requirement: Automatic events and the element
The automatic events SHALL use the settings the operations use, from the element or from the properties.

#### Scenario: Element and no operation
- **WHEN** the application has the element, no operation of the extension and `tenavu.trace.flows.enabled` true
- **THEN** the flow events carry the element's `environmentName`

### Requirement: Lists of values
`level`, `tracePoint` and `outcomeCategory` of the operations and `level` of the scope SHALL offer exactly the values of the contract as a list in the editor, and SHALL still take the text of the contract: no XML value changes.

#### Scenario: The list
- **WHEN** the value provider of `tracePoint` is asked
- **THEN** it lists `server.start`, `server.end`, `consumer.start`, `consumer.end`, `internal` and `error`, and for the scope the three it writes

#### Scenario: A value outside the list
- **WHEN** `level` is `FATAL`
- **THEN** the event is written at `INFO` and one warning names `level`, as before

### Requirement: Examples in the help text
Every field of the operations, the scope and the element SHALL have a help text with an example value; `processStage`, `outcome` and `eventName` SHALL show a value in the form the contract requires.

#### Scenario: Help of a free field
- **WHEN** the extension model is read
- **THEN** each parameter has a description with an example, and the example of `processStage` is lowercase snake_case

#### Scenario: A field without help
- **WHEN** a parameter is added without a description
- **THEN** a test of the build fails and names it
