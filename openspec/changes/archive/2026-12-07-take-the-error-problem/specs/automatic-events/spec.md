## ADDED Requirements

### Requirement: Partial on the automatic end
When `vars.tenavuOutcome` is `partial` and no error left the flow, the automatic end SHALL have outcome `partial`, with the category `vars.tenavuFailedStatuses` gives (`trace-point-context`). The comparison is exact; any other value is ignored, with a warning that does not repeat it; when an error left the flow the variable is ignored.

#### Scenario: Partial
- **WHEN** a flow answers 200 with `tenavuOutcome` `partial` and `tenavuFailedStatuses` `[500]`
- **THEN** `server.end` has `partial` and `technical`

#### Scenario: Error left the flow
- **WHEN** the flow sets `partial` and then fails
- **THEN** the end has outcome `failure`

#### Scenario: Another value
- **WHEN** `tenavuOutcome` is `done`
- **THEN** the outcome is computed from the status and one warning names the variable
