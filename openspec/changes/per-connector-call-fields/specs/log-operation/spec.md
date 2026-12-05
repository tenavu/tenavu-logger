## MODIFIED Requirements

### Requirement: Attributes
Each entry of `attributes` SHALL be a top-level field. Before masking, an entry SHALL be left out when the schema rejects its key (`db.query.text` always; `file.path`, `file.name` and `file.directory` in an event at INFO or above), its key starts with `tenavu.` or `otel.`, is `trace_id` or `span_id`, or is one the operation fills. After masking, one whose value the schema rejects SHALL be left out. A null value is left out silently.

#### Scenario: Semantic convention attributes
- **WHEN** `http.request.method` and `com.acme.order_id` are passed
- **THEN** both are in the event

#### Scenario: Rejected entries
- **WHEN** `service.name`, `tenavu.outcome`, `trace_id`, `orderId` and `http.response.status_code` `"abc"` are passed
- **THEN** none changes the event, which is valid, and one warning is logged for each rule that left an entry out

#### Scenario: Keys a call never writes
- **WHEN** `db.query.text` is passed at DEBUG, and `file.name` at INFO and at DEBUG
- **THEN** only the DEBUG event holds `file.name`, and one warning names each key left out
