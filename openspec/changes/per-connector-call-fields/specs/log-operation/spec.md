## MODIFIED Requirements

### Requirement: Public names
The extension SHALL be `Tenavu Logger`, prefix `tenavu-logger`, namespace `http://tenavu.com/schema/mule/tenavu-logger`, operations `log` and `log-to-target`, and scope `log-request`. The operations SHALL require `message`; optional strings `level`, `eventName`, `tracePoint`, `processStage`, `outcome`; optional, of any type, `content`, `payload`, `messageAttributes` (also on the scope), `error`, `status`; the optional map `attributes`. All accept expressions; the scope's `attributes` only an expression.

#### Scenario: Names in the schema
- **WHEN** the extension is built
- **THEN** its XML schema has that namespace, the two operations and the scope; the operations have those parameters with `message` required; the scope `level`, `message`, `eventName`, `processStage`, `peer`, `payload`, `messageAttributes` and `attributes`, none required; none has another besides the `target` and `targetValue` Mule adds to `log-to-target` and the scope

#### Scenario: Visible parameters
- **WHEN** a flow writes only `tracePoint` and `message`
- **THEN** the XML is valid and `payload`, `messageAttributes`, `error` and `status` take their defaults

### Requirement: Attributes
Each entry of `attributes` SHALL be a top-level field. Before masking, an entry SHALL be left out when the schema rejects its key (contract §1 "What a call's fields NEVER carry"), its key starts with `tenavu.` or `otel.`, is `trace_id` or `span_id`, or is one the operation fills. After masking, one whose value the schema rejects SHALL be left out. A null value is left out silently.

#### Scenario: Semantic convention attributes
- **WHEN** `http.request.method` and `com.acme.order_id` are passed
- **THEN** both are in the event

#### Scenario: Rejected entries
- **WHEN** `service.name`, `tenavu.outcome`, `trace_id`, `orderId` and `http.response.status_code` `"abc"` are passed
- **THEN** none changes the event, which is valid, and one warning is logged for each rule that left an entry out

#### Scenario: Keys a call never writes
- **WHEN** `db.query.text` is passed at DEBUG, and `file.name` at INFO and at DEBUG
- **THEN** only the DEBUG event holds `file.name`, and one warning names each key left out
