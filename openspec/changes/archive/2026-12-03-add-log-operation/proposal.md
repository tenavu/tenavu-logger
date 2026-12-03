# Proposal

## Why

The module holds the data policy engine and nothing a Mule application can use. It must become a Mule extension that writes the contract's log event, reading policies and packs from company jars.

"Contract" means `tenavu/tenavu-contract` `docs/contract.md` and `schemas/log-event.schema.json`.

## What Changes

- The module becomes a Mule SDK extension, minimum runtime 4.9, Java 17, without a configuration element and without a parent POM.
- Two operations, XML prefix `tenavu-logger`:
  - `tenavu-logger:log` writes one event and never touches the Mule message.
  - `tenavu-logger:log-to-target` writes the same event and returns it, for `target`.
- Parameters: `level`, `message`, `eventName`, `tracePoint`, `processStage`, `outcome`, `content`, `payload`, `attributes`.
- The data policy loads at deployment, once per application, from the application and its jars. A policy that cannot load fails the deployment.
- `mvn clean verify` runs MUnit, a failsafe check of the lines written and `maven-invoker-plugin` applications.

## Capabilities

### New Capabilities

- `log-operation`: what the operations put in the event, how they mask, limit and write it, and how they load the policy.

### Modified Capabilities

none

## Impact

`pom.xml` (packaging `mule-extension`, MuleSoft public repository), a new package `com.tenavu.logger`, MUnit suites, `src/it` projects (one with a company jar module), failsafe, README, architecture and ADRs. The engine does not change.

## Out of scope

- The outbound call scope (SW-296), the error and audit connectors.
- `trace_id` and `span_id`: no supported way to read them on 4.9 was found.
- Filling `exception.*` and `error.type` from the Mule error; the caller passes them in `attributes`.
- A configurable size or input limit, asynchronous masking.
- Masking `tenavu.correlation_id` (open question 7).
- Log layout: what the platform or the application's `log4j2.xml` adds around the line.
- CI (SW-294), release and publication.

## Implicit requirements

- Errors and invalid input: after Mule evaluates the parameters, logging does not fail the flow; what cannot be masked becomes `[REDACTED]`, what the schema rejects is left out with a warning. Policy and property errors fail the deployment.
- Limits: requirements "Event size" and "Large input". Java values are already in memory and are not bounded: a large one is masked whole on the flow's thread, then dropped by the event limit.
- Repetition and idempotency: n/a: each call writes one event; nothing is stored.
- Concurrency: requirement "Policy loading".
- Security: requirements on payload, stack trace, content forms and masking.
- Logs and observability: requirement "Writing the event"; requirement "Warnings".

## Open questions

Each has the answer the spec is written with; gate 1 settles them.

1. Two operations (`log`, `log-to-target`), because an operation that returns a value replaces the payload when there is no `target`. Alternative: one operation that returns the event.
2. Environment properties `tenavu.environment.name` (required) and `tenavu.service.version` (optional). The contract must name them first, in its own pull request, together with "`trace_id` and `span_id` when the connector can read them".
3. A missing `tenavu.environment.name` fails the deployment. Alternative: write `unknown`.
4. The parameter is `message` (event field `body`), and the map of extra fields is `attributes`.
5. Verification on CloudHub 2.0 with the Anypoint trial (expires 2026-12-12): a throwaway application, deployed only with the approver's yes.
6. A JSON or text input over 1 MiB is not parsed and becomes `[REDACTED]`.
7. `tenavu.correlation_id` passes unmasked by the contract, and Mule can take it from a caller's header (not verified here). Written as: keep the contract and say so in the README. Alternative: change the contract to run the floor detectors on it.

## Documentation

`README.md`, `docs/architecture.md`, `docs/adr/0001` and a new ADR; after merge, the tenavu home and a spike note in the brain vault.
