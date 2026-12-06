## ADDED Requirements

### Requirement: Secret held as text
The engine SHALL implement the floor detector `secret_assignment` of contract §2 "Detectors" on every string it masks, in the same pass as the other secret detectors: the match is the floor name and its value, replaced as a whole, and overlapping spans merge (contract §2 "Order").

#### Scenario: Name and value in text
- **WHEN** vector cases `floor-assignment-equals`, `floor-assignment-colon` and `floor-assignment-json-in-string` run
- **THEN** each output equals its expected value

#### Scenario: Element and header line
- **WHEN** vector cases `floor-assignment-xml-element`, `floor-assignment-cookie-line` and `floor-assignment-authorization-line` run
- **THEN** each output equals its expected value

#### Scenario: Longer names and the placeholder
- **WHEN** a string holds `newPassword=abc`, `db_password=x` or `access_token=REDACTED`
- **THEN** it is left as it is

### Requirement: Spaced IBAN and phone forms
The `iban` detector SHALL also find groups of four characters one space apart, checked by mod 97 without the spaces, and `phone_e164` SHALL allow one space, dot or hyphen between digits (contract §2 "Detectors").

#### Scenario: Groups and separators
- **WHEN** vector cases `default-iban-in-groups`, `default-phone-with-separators` and `default-phone-not-a-timezone` run
- **THEN** each output equals its expected value

#### Scenario: Groups that fail the check
- **WHEN** vector case `default-iban-in-groups-bad-checksum` runs
- **THEN** the output equals its expected value

### Requirement: Single separators in a card number
The `pan` procedure SHALL join groups of digits separated by one space, hyphen, tab, U+00A0 or U+202F (contract §2 "The `pan` procedure").

#### Scenario: Tab and no-break spaces
- **WHEN** vector case `floor-pan-single-separators` runs
- **THEN** its output equals its expected value

#### Scenario: Two separators
- **WHEN** a number is split by two tabs
- **THEN** the groups stay apart and a group that fails Luhn alone is left

## MODIFIED Requirements

### Requirement: Floor names by the last segment
A top-level attribute whose key is a floor name whole, or whose last dot-separated segments make one, SHALL be removed and its key returned as a masked path (contract §2 "Values outside `content` and `payload`"). The exact envelope keys SHALL NOT be checked. A key a floor detector changes SHALL be removed without being returned, even when it also holds a floor name.

#### Scenario: Last segment
- **WHEN** attributes `service.token` and `http.request.header.authorization` hold opaque values
- **THEN** both are removed and both keys are returned

#### Scenario: Several segments
- **WHEN** attributes `com.acme.api.key` and `app.client.secret` hold opaque values
- **THEN** both are removed and both keys are returned

#### Scenario: Floor name elsewhere in the key
- **WHEN** attributes are named `app.token.type`, `app.tokenizer` and `app.api.key.id`
- **THEN** all three pass

#### Scenario: Card number and floor name in one key
- **WHEN** a key holds a card number and ends in `.token`
- **THEN** the attribute is removed and no path is returned
