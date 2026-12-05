# Proposal

## Why

Events of one record cannot be found across applications: nothing says which API-led layer wrote a line, which record it is about, or whether a failure is the caller's or the system's (SW-327). The SW-327 spike (2026-12-05, Mule CE 4.9.0 and 4.11.0) found no supported way for the extension to add a header or property to an outbound call without a change in the application's XML.

"Contract" means `tenavu/tenavu-contract` `docs/contract.md` as amended for SW-327: section 1 "API layer", "Business key" and "Outcome category", their schema fields and the vectors in `trace-points/fields.json`.

## What Changes

- Property `tenavu.api.layer` (`experience`, `process`, `system`), written on every event.
- `log` and `log-to-target` gain `businessKey`, used at `server.start` and `consumer.start`; every later event of the execution carries `tenavu.business.key`. A key the data policy would change is left out.
- Property `tenavu.business_key.adopt`: whether a received key is adopted; off by default only on the `experience` layer.
- Without `businessKey`, `server.start` adopts the request header `x-tenavu-business-key` and `consumer.start` the JMS user property `tenavu_business_key`.
- Two DataWeave functions for the sender, one line per call: `TenavuLogger::businessHeaders(value)` and `TenavuLogger::businessProperties(value)`.
- `tenavu.outcome_category` (`business`, `technical`) on `server.end` and `consumer.end` that did not succeed; `log` and `log-to-target` gain `outcomeCategory`.

## Capabilities

### New Capabilities

- `business-trail`: the API layer, the business key, its propagation and the outcome category.

### Modified Capabilities

- `log-operation`: "Public names" gains the two parameters and the two functions.

## Impact

`Settings` (the layer), `FlowStarts` (also holds the business key of an execution), `LogOperations`, `LogEvent`, `TracePointFields` (adoption, category), `OutboundCall` (layer and key on the call's events), a new class of expression functions, the contract pin and vectors, MUnit (HTTP and JMS between two flows), README, `docs/architecture.md`, `docs/performance.md`. No new dependency.

## Out of scope

- Changing an outbound call without a line in the application: no supported way (spike).
- Propagation over VM (no message properties) and over AMQP, Anypoint MQ, IBM MQ, Kafka and batch: their connectors or modules cannot be run here without an enterprise licence or were not measured; listed under "Not verified" (SW-341).
- `trace_id` and `span_id` (SW-342); W3C `baggage`.
- A business key given after the flow's start, more than one key, a key on audit events.
- A business key in `log-request` as a parameter of its own.

## Implicit requirements

- Errors and invalid input: a layer outside the three values fails the deployment; a key outside the value rule is left out with a warning that never holds it; an unknown `outcomeCategory` is ignored with a warning; a failure reading an inbound header or property follows "Context never fails the flow"; the two functions never raise an error and return an empty object.
- Limits: a key is at most 128 code points; keys are held for at most 10,000 executions with no end and the last 1,000 ended ones.
- Repetition and idempotency: a second `server.start` or `consumer.start` of the same Mule event replaces the key when it has a usable one, and keeps it when it has none.
- Concurrency: the map of keys is synchronized, as the map of flow starts is.
- Security: a key the floor or a detector would change is left out; adoption is off by default on the `experience` layer; the functions send only printable ASCII that no floor or neutral detector matches; a received key is untrusted and follows the same rules.
- Logs and observability: this is the product.

## Open questions for G1

1. Names, permanent from 1.0.0: `tenavu.api.layer`, `tenavu.business.key`, `tenavu.outcome_category`, `tenavu.business_key.adopt`, header `x-tenavu-business-key`, property `tenavu_business_key`, parameters `businessKey` and `outcomeCategory`, functions `TenavuLogger::businessHeaders` and `TenavuLogger::businessProperties` (this call form ran on CE 4.9.0 and 4.11.0 in the spike). Recommended: as written.
2. Adoption off by default on the `experience` layer, on elsewhere, `tenavu.business_key.adopt` overriding. Added after the contract review: a caller from outside could otherwise tie its traffic to another record. Recommended: yes.
3. `outcomeCategory`: you defined the category from the status and the outcome; this parameter, which lets the application say it, is an addition. Recommended: keep it, it is the only way to mark a failure of your own as technical or business against the status.
4. The key is given only at the start of the flow (the card): an id created during the flow cannot become the key. Recommended: keep for 1.0.0 only if no flow of yours needs it.
5. What is sent is checked by the floor and the neutral detectors only: a function has no access to the application's policy or a pack. Recommended: accept.

## Documentation

`README.md` (the property, the parameters, the functions, propagation per connector, limits), `docs/architecture.md`, `docs/performance.md`. After merge, in the brain vault: `10-personal/projects/mulesoft/tenavu/_index.md` and `reference/contrato.md`.
