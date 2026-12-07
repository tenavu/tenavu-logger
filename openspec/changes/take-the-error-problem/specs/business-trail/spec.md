## MODIFIED Requirements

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
