# connector-config Specification

## Purpose
The global configuration element of the connector, where a developer sees and sets what the application needs, and the lists and examples of the operations' fields in Studio.

## ADDED Requirements

### Requirement: No expression in the element
A field of `tenavu-logger:config` SHALL take a text or a property and never an expression.

#### Scenario: A property
- **WHEN** `environmentName` is `${tenavu.environment.name}`
- **THEN** the events carry the property's value

### Requirement: The configuration element
The extension SHALL give the global element `tenavu-logger:config` with the optional fields `environmentName`, `serviceVersion`, `apiLayer`, `payloadEnabled`, `summaryEnabled`, `businessKeyAdopt` and `logHeaders`. Each field SHALL take its value from the property of the same meaning (`tenavu.environment.name`, `tenavu.service.version`, `tenavu.api.layer`, `tenavu.payload.enabled`, `tenavu.summary.enabled`, `tenavu.business_key.adopt`, `tenavu.log.headers`) when the element does not set it.

#### Scenario: Element with placeholders
- **WHEN** the element sets `environmentName="${tenavu.environment.name}"` and the property is `prod`
- **THEN** every event has `deployment.environment.name` `prod`

#### Scenario: Properties only
- **WHEN** the application has no element and sets `tenavu.environment.name`
- **THEN** the events are the same as with the element

#### Scenario: No value anywhere, no element
- **WHEN** the application has no element and no property gives the environment
- **THEN** the deployment fails and the message names `tenavu.environment.name`

#### Scenario: No value anywhere, with the element
- **WHEN** the element does not set `environmentName` and no property gives it
- **THEN** the deployment succeeds, the first use writes one warning that names `tenavu.environment.name`, and no event is written

### Requirement: One element, read once
An application SHALL have at most one `tenavu-logger:config`; more SHALL fail the deployment naming them, when it has an operation of the extension or automatic events. A deployment line SHALL say whether the settings come from the element or the properties. An element that cannot be read SHALL give one warning and no event, and be read again at the next use.

#### Scenario: Two elements
- **WHEN** an application with an operation declares two `tenavu-logger:config`
- **THEN** the deployment fails and the message names both

#### Scenario: Not there yet
- **WHEN** the element cannot be read at one use and can at the next
- **THEN** the first writes nothing and the second writes with the element's values

### Requirement: Element and properties agree
When the element and a property both give a value for a field and the values differ, the first use SHALL write one warning naming the field and the property, never the values, and no event, however many components and flows use it; `log-json` SHALL return null; flows SHALL go on. The hash key SHALL NOT be a field of the element.

#### Scenario: Different values
- **WHEN** the element has `environmentName="test"` and `tenavu.environment.name` is `prod`
- **THEN** one warning names `environmentName` and `tenavu.environment.name`, no event is written and the flow answers

#### Scenario: A wrong value in the element
- **WHEN** the element gives `apiLayer="middle"`
- **THEN** the first use writes the property's own message, `tenavu.api.layer must be experience, process or system`, and no event

#### Scenario: Hash key
- **WHEN** the schema of the extension is read
- **THEN** no field of the element carries the hash key

### Requirement: Automatic events and the element
The automatic events SHALL use the settings the operations use, from the element or from the properties.

#### Scenario: Element and no operation
- **WHEN** the application has the element, no operation of the extension and `tenavu.trace.flows.enabled` true
- **THEN** the flow events carry the element's `environmentName`

### Requirement: Lists of values
`level`, `tracePoint` and `outcomeCategory` of the operations, `level` of the scope and `apiLayer`, `payloadEnabled`, `summaryEnabled` and `businessKeyAdopt` of the element SHALL offer exactly their values as an open list in the editor: no XML value changes and another text is still taken.

#### Scenario: The list
- **WHEN** the value provider of `tracePoint` is asked
- **THEN** it lists `server.start`, `server.end`, `consumer.start`, `consumer.end`, `internal` and `error`

#### Scenario: A value outside the list
- **WHEN** `level` is `FATAL`
- **THEN** the event is written at `INFO` and one warning names `level`, as before

### Requirement: Examples in the help text
Every field of the operations, the scope and the element SHALL have a summary and, but for those that default to the message, an example value; `processStage`, `outcome` and `eventName` SHALL show a value in the form the contract requires.

#### Scenario: Help of a free field
- **WHEN** the extension model is read
- **THEN** each parameter has a summary and an example, and the example of `processStage` is lowercase snake_case

#### Scenario: A field without help
- **WHEN** a parameter is added without a summary
- **THEN** a test of the build fails and names it
