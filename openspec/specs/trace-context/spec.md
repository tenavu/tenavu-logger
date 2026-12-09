# trace-context Specification

## Purpose
When and from where `log`, `log-json` and `log-request` fill the trace and span ids of an event (contract section 1, field table).

## Requirements

### Requirement: Ids from the runtime
`log`, `log-json` and `log-request` SHALL write `trace_id` and `span_id` from the W3C `traceparent` the runtime gives the operation for the event being written, sampled or not. Both events of `log-request` carry the ids read when the scope starts.

#### Scenario: Inside a trace
- **WHEN** the runtime gives `00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01` and a flow calls `log`
- **THEN** the event has `trace_id` `4bf92f3577b34da6a3ce929d0e0e4736` and `span_id` `00f067aa0ba902b7`, and passes the contract's schema

#### Scenario: Not sampled
- **WHEN** the runtime gives the same value ending in `-00`
- **THEN** the event has both ids

#### Scenario: log-json
- **WHEN** a flow calls `log-json` inside a trace with a `target`
- **THEN** the written line and the target have the same `trace_id` and `span_id`

#### Scenario: Debug extra line
- **WHEN** a debug session follows an execution inside a trace
- **THEN** the extra line has the ids of its original (contract section 1, "Debug session")

#### Scenario: Scope
- **WHEN** a `log-request` wraps a call inside a trace
- **THEN** `client.start` and `client.end` have the same `trace_id` and `span_id`, also when the call fails

### Requirement: No id without the runtime's
The connector SHALL write neither id when the runtime gives no `traceparent`, a value that is not a valid version `00` one (an all-zero id included), or the read fails. It NEVER makes one up or fails the flow for it.

#### Scenario: No traceparent
- **WHEN** the runtime gives the operation none, as Mule CE 4.9.0 does and 4.11.7 with trace export off
- **THEN** its events have no `trace_id` and no `span_id`

#### Scenario: Not a traceparent
- **WHEN** the runtime gives `00-0000-00` or an all-zero trace id, or the read throws
- **THEN** the event is written with neither id and the flow goes on
