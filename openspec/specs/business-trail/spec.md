# business-trail Specification

## Purpose
How events say which API-led layer wrote them and which record they are about, how that record follows a call to the next application, and who has to act on a failure (contract section 1).

## Requirements

### Requirement: API layer
The extension SHALL write the property `tenavu.api.layer` as `tenavu.api.layer` on every event of the operations and the scope. Absent or empty, the field SHALL be left out. A value other than `experience`, `process` or `system` SHALL fail the deployment, naming the property.

#### Scenario: Layer set
- **WHEN** the property is `process` and a flow logs and makes a call inside the scope
- **THEN** every event holds `tenavu.api.layer` `process`

#### Scenario: No layer
- **WHEN** the property is absent or empty
- **THEN** no event has the field

#### Scenario: Wrong layer
- **WHEN** the property is `Process`
- **THEN** the deployment fails and the message names `tenavu.api.layer`

### Requirement: Business key of an execution
`businessKey` given to `server.start` or `consumer.start` SHALL be written as `tenavu.business.key` on that event and every later event of the same execution: private flows, sub-flows, routes, `async` blocks and the scope included. It SHALL follow the contract's value rule. The key SHALL be taken also when the start's level is disabled.

#### Scenario: Carried to later events
- **WHEN** `server.start` has `businessKey` `ORD-1`, then a private flow logs, a `scatter-gather` route logs, a call runs inside the scope, `server.end` is logged and an `async` block logs after it
- **THEN** all those events hold `tenavu.business.key` `ORD-1`

#### Scenario: Start below the level
- **WHEN** the logger is at `INFO` and `server.start` at `DEBUG` has `businessKey` `ORD-1`
- **THEN** a later `INFO` event holds `ORD-1`

#### Scenario: Unusable key
- **WHEN** `businessKey` is an object or 129 characters long, with no header received
- **THEN** no event has the field and one warning names `businessKey` without the value

### Requirement: Business key and the data policy
The floor and detectors in effect SHALL run on the key as on a top-level value. When they would change it, `tenavu.business.key` SHALL be left out of every event and recorded in `tenavu.masked_fields`, and the key SHALL NOT be held.

#### Scenario: Card number
- **WHEN** `businessKey` is a card number
- **THEN** no event holds it, in clear or masked, and `server.start` names `tenavu.business.key` in `tenavu.masked_fields`

### Requirement: Where a key is given
`businessKey` on any other trace point, or without one, SHALL be ignored with a warning. An entry of `attributes` named `tenavu.business.key` SHALL be left out on every point. A start with a usable key SHALL replace only what is held under its own Mule event id; a start without one SHALL keep what is held and SHALL NOT remove it.

#### Scenario: Given too late
- **WHEN** an `internal` event passes `businessKey`
- **THEN** that event and the later ones have no key from it, and a warning names `server.start` and `consumer.start`

#### Scenario: Second start without a key
- **WHEN** `server.start` has `businessKey` `ORD-1` and a second start of the same Mule event has none
- **THEN** the second start and the later events still hold `ORD-1`

#### Scenario: Start without a key in a referenced flow
- **WHEN** the source flow holds `ORD-1` and a private flow logs `consumer.start` without a key
- **THEN** the events of both flows still hold `ORD-1`

#### Scenario: Caller of a referenced flow
- **WHEN** only a private flow logs `server.start` with a key
- **THEN** an event its caller logs afterwards has no key

### Requirement: Keys held
The extension SHALL hold the keys of at most 10,000 executions with no end, dropping the least recently used with one warning, and, apart from them, the last 1,000 ended ones. `server.end` and `consumer.end` end the key they find as the flow duration finds its start, also from a referenced flow.

#### Scenario: Ended executions do not evict a live one
- **WHEN** one execution holds a key and 10,001 others give a key and end
- **THEN** the first one still has its key

#### Scenario: End in a referenced flow
- **WHEN** the source flow holds a key and `server.end` is logged in a private flow it calls
- **THEN** the key counts as ended

#### Scenario: Bounded
- **WHEN** 10,001 executions give a key and none ends
- **THEN** the least recently used key is no longer held and one warning says the map is full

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

### Requirement: Adopting can be switched
The property `tenavu.business_key.adopt` (`true` or `false`) SHALL say whether a received key is adopted. Absent or empty, the extension SHALL adopt unless `tenavu.api.layer` is `experience`. Another value SHALL fail the deployment, naming the property.

#### Scenario: Experience layer
- **WHEN** the layer is `experience`, the property is absent and a request carries the header
- **THEN** no event has the key; with the property `true`, the events hold it

#### Scenario: Wrong value
- **WHEN** the property is `yes`
- **THEN** the deployment fails and the message names `tenavu.business_key.adopt`

### Requirement: Business key sent
`TenavuLogger::businessHeaders(value)` SHALL return `{"x-tenavu-business-key": v}` and `TenavuLogger::businessProperties(value)` `{"tenavu_business_key": v}`, `v` being the value after the value rule, as a string. Each SHALL return `{}`, never an error, when the rule leaves the value out, it holds a comma, it holds a character outside printable ASCII or it matches a floor or neutral detector.

#### Scenario: Sent
- **WHEN** an `http:request` has `TenavuLogger::businessHeaders(vars.key)` in its headers, `vars.key` being read from the target of `log-json` at `server.start`
- **THEN** the receiver gets the header `x-tenavu-business-key` with the key the events hold

#### Scenario: Nothing to send
- **WHEN** the value is null, `jane@example.com`, a card number, `ORD,1` or holds a line break between characters
- **THEN** the function returns `{}` and the call runs without the header

### Requirement: Outcome category
On `server.end` and `consumer.end` whose `tenavu.outcome` is not `success`, the extension SHALL write `tenavu.outcome_category` by the contract's order: the given `outcomeCategory`, then `technical` for a `partial` with a technical failed status (`trace-point-context`), then `business` for any other outcome than `failure`, then `business` for a `server.end` status 400 to 499 other than 401, 403, 407, 408 and 429, else `technical`.

#### Scenario: Vectors
- **WHEN** each `outcome_category` vector of the pinned contract runs
- **THEN** the category is the expected one

#### Scenario: Rejected request and timeout
- **WHEN** `server.end` has status `422`, and another has status `504`
- **THEN** the categories are `business` and `technical`

#### Scenario: Success
- **WHEN** the outcome is `success` and `outcomeCategory` is `business`
- **THEN** the event has no category

#### Scenario: Partial
- **WHEN** `server.end` has `partial` with `failedStatuses` `[503]`
- **THEN** the category is `technical`

### Requirement: Category given
`outcomeCategory` SHALL be used only on `server.end` and `consumer.end` and only as `business` or `technical`; another value or another trace point SHALL be ignored with a warning that holds no value. An entry of `attributes` named `tenavu.outcome_category` SHALL be left out.

#### Scenario: Wrong category
- **WHEN** `outcomeCategory` is `timeout` on a failed `server.end` with status `500`
- **THEN** the category is `technical` and a warning names `outcomeCategory`
