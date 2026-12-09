## MODIFIED Requirements

### Requirement: Content forms
`content` SHALL become `tenavu.content`, read by its media type whatever its Java class: `application/json`, `text/json` and `+json` masked as JSON, Java values by structure, `text/plain` as a string; `payload`, the upstream body of an error and a business key SHALL read the same JSON types. Any other type, a Java value the data policy does not accept, or content that cannot be read SHALL become `[REDACTED]` at that place. Without `content` the event SHALL have no `tenavu.content`.

#### Scenario: JSON and Java values
- **WHEN** the same object with a `password` is given as JSON, as a JSON string with that media type and as a Java value
- **THEN** all three events hold the object without the password

#### Scenario: JSON typed text/json
- **WHEN** `content` is an object with a `password`, typed `text/json`
- **THEN** `tenavu.content` holds the object without the password

#### Scenario: XML content
- **WHEN** `content` is `text/xml` or `application/xml` with a `password`
- **THEN** `tenavu.content` is `[REDACTED]`

#### Scenario: Unaccepted Java value
- **WHEN** a Java value holds a date
- **THEN** the date is `[REDACTED]` and the rest is written

#### Scenario: No content
- **WHEN** the payload holds data, `content` is not given and the level is INFO
- **THEN** the event has no `tenavu.content` and no `tenavu.payload`
