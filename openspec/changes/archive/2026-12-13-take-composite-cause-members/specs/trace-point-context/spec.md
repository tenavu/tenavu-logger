## MODIFIED Requirements

### Requirement: Problem fields
On `error`, a `problem` (JSON text or object, the body of contract section 3) SHALL add `tenavu.problem.type`, `code`, `origin`, `causes` and `causes_omitted` as section 3 "In the log" states. A cause SHALL take `referenceId` and `upstreamCode` as the schema does; an `upstreamCode` a detector in effect would change SHALL be left out of its cause, not masked. A member the schema rejects is left out with a warning; `causes` is judged whole and `causes_omitted` goes with it. On another trace point `problem` is ignored with a warning.

#### Scenario: Composite problem
- **WHEN** `error` is logged with a 502 problem that has `code`, `origin` and two causes, one detail holding an e-mail address
- **THEN** the event is valid, holds `type`, `code`, `origin` and both causes with the address masked

#### Scenario: Cause of a composite response
- **WHEN** a cause has `referenceId` `newContact` and `upstreamCode` `PROCESSING_HALTED`
- **THEN** the event holds both members of that cause as given and no warning

#### Scenario: Upstream code a detector would change
- **WHEN** a cause has an `upstreamCode` that the floor or a detector would change, and a `referenceId`
- **THEN** that cause keeps its other members, has no `upstreamCode` and records no masked path for it

#### Scenario: Members the schema rejects
- **WHEN** a cause has an empty `referenceId`, or an `upstreamCode` with a space or over 80 characters
- **THEN** the event has no `tenavu.problem.causes` and one warning that holds no value

#### Scenario: Not a problem
- **WHEN** `problem` is `oops`, and in another event has 21 causes
- **THEN** the first has no `tenavu.problem.*`, the second no causes, each with a warning that holds no value

#### Scenario: Forms of the problem
- **WHEN** `problem` is the same body as a String, a JSON stream held in a variable and an object, and in another case is over 1 MiB
- **THEN** the first three give the same fields; the last is not read and warns

#### Scenario: Another trace point
- **WHEN** `internal` is logged with a `problem`
- **THEN** the event has no `tenavu.problem.*` and one warning names `problem`
