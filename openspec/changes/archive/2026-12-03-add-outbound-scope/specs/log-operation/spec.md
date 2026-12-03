## MODIFIED Requirements

### Requirement: Public names
The extension SHALL be named `Tenavu Logger`, with XML prefix `tenavu-logger`, namespace `http://tenavu.com/schema/mule/tenavu-logger`, operations `log` and `log-to-target`, and scope `log-request`. `message` SHALL be required in the operations; `level`, `eventName`, `tracePoint`, `processStage` and `outcome` optional strings; `content`, `payload` and the map `attributes` optional. The scope's are in `outbound-request-logging`; its `attributes` is an expression only. All accept expressions.

#### Scenario: Names in the schema
- **WHEN** the extension is built
- **THEN** its XML schema has that namespace, the two operations and the scope; the operations have those parameters with `message` required, the scope `level`, `message`, `eventName`, `processStage` and `attributes`, none required; none has another besides the `target` and `targetValue` Mule adds to `log-to-target` and the scope
