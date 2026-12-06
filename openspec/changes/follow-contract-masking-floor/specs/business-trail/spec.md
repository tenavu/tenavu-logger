## ADDED Requirements

### Requirement: Received key folded into one line
A received value that holds a comma SHALL NOT be adopted, as an intermediary may fold a repeated header into one line (contract §1 "Business key"); a warning SHALL say so, naming no value. A `businessKey` the application gives MAY hold a comma.

#### Scenario: Folded header
- **WHEN** the request header is `A-1, B-2` and `server.start` has no `businessKey`
- **THEN** no event has the field and the flow continues

#### Scenario: Folded property
- **WHEN** the JMS property `tenavu_business_key` is `A-1,B-2`
- **THEN** no event has the field

#### Scenario: Comma in the application's value
- **WHEN** `businessKey` is `A,B`
- **THEN** the events hold `A,B`

### Requirement: Key with a comma is not sent on
The expressions that give a business key to an outbound call SHALL give an empty map for a value that holds a comma, because a receiver does not adopt one (contract §1 "Business key", sending it on).

#### Scenario: Comma in the key
- **WHEN** the key held is `ORD,1`
- **THEN** both expressions return an empty map
