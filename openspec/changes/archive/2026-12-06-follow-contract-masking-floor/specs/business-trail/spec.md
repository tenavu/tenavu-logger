## MODIFIED Requirements

### Requirement: Business key received
Without a usable `businessKey`, `server.start` SHALL adopt the request header `x-tenavu-business-key`, whatever its case, and `consumer.start` the JMS user property `tenavu_business_key`, from `messageAttributes`, under the same value rule and data policy. A header that arrives more than once, or a received value that holds a comma, SHALL NOT be adopted (contract §1 "Business key"). A usable `businessKey` SHALL win. A start SHALL adopt only when the execution holds no key.

#### Scenario: HTTP hop
- **WHEN** a request carries `X-Tenavu-Business-Key: ORD-1` and `server.start` has no `businessKey`
- **THEN** the events of that execution hold `ORD-1`

#### Scenario: JMS hop
- **WHEN** a message published with `TenavuLogger::businessProperties('ORD-1')` is consumed and `consumer.start` is logged
- **THEN** the events of that execution hold `ORD-1`

#### Scenario: VM hop
- **WHEN** a flow that holds a key publishes to VM and the consumer logs `consumer.start` without a key
- **THEN** the consumer's events have no key

#### Scenario: Own value wins, or the received one
- **WHEN** the header is `A` and `businessKey` is `B`, and in another request `businessKey` is an object
- **THEN** the first holds `B` and the second `A`

#### Scenario: Key already held
- **WHEN** the source flow holds `ORD-1` and a private flow logs `server.start` with no `businessKey`, the request header being `X`
- **THEN** the events of both flows hold `ORD-1`

#### Scenario: Not adoptable
- **WHEN** the header is 5,000 characters long, or arrives twice
- **THEN** no event has the field and the flow continues

#### Scenario: Folded header
- **WHEN** the request header is `A-1, B-2` and `server.start` has no `businessKey`
- **THEN** no event has the field and the flow continues

#### Scenario: Folded property
- **WHEN** the JMS property `tenavu_business_key` is `A-1,B-2`
- **THEN** no event has the field

#### Scenario: Comma in the application's value
- **WHEN** `businessKey` is `A,B`
- **THEN** the events hold `A,B`

### Requirement: Business key sent
`TenavuLogger::businessHeaders(value)` SHALL return `{"x-tenavu-business-key": v}` and `TenavuLogger::businessProperties(value)` `{"tenavu_business_key": v}`, `v` being the value after the value rule, as a string. Each SHALL return `{}`, never an error, when the rule leaves the value out, it holds a comma, it holds a character outside printable ASCII or it matches a floor or neutral detector.

#### Scenario: Sent
- **WHEN** an `http:request` has `TenavuLogger::businessHeaders(vars.key)` in its headers, `vars.key` being read from the target of `log-to-target` at `server.start`
- **THEN** the receiver gets the header `x-tenavu-business-key` with the key the events hold

#### Scenario: Nothing to send
- **WHEN** the value is null, `jane@example.com`, a card number, `ORD,1` or holds a line break between characters
- **THEN** the function returns `{}` and the call runs without the header
