# Proposal

## Why

A flow gets `server.start`, `server.end` and the call events only where the developer writes them (SW-330, SW-324). ADR-007's principle is "the developer declares once, the connector repeats". The spikes of 2026-12-05 showed that Mule's pipeline notifications and a processor interceptor, registered by a `registry-bootstrap.properties` in the extension's jar, give these events with no XML, on Mule CE 4.9.0 and 4.11.0 locally and on CloudHub 2.0 with 4.9.24 and 4.13.2.

"Contract" means `tenavu/tenavu-contract` section 1. It gains a part "Automatic events", changed first in its own pull request, which owns the family behaviour: the `tenavu.trace.*` properties and their values; `server.*` only for an HTTP listener; `vars.httpStatus` as the only status; "ended with an error" meaning the error left the flow; bodies and flow name; levels (INFO, ERROR on failure) and no DEBUG extras whatever the category's level; the business key at an automatic start; the list of call and publish operations; and the duplicate rules.

## What Changes

- Opt-in, off by default, decided at deployment: `tenavu.trace.flows.enabled` writes the start and end of every execution a flow's source starts; `tenavu.trace.calls.enabled` writes the events of outbound calls.
- `tenavu.trace.flows.exclude`, `tenavu.trace.calls.connectors` and `tenavu.trace.peers.<config-ref>` narrow and name them.
- What is written by hand is not written again: a flow that logs its start gets no automatic start, an execution that logged its end gets no automatic end, and a call inside `log-request` gets no automatic call event.
- No element of the connector is needed: the dependency and the properties are enough.

Call operations: `http:request`; `wsc:consume`; `db` `select`, `insert`, `update`, `delete`, `stored-procedure`, `bulk-insert`, `bulk-update`, `bulk-delete`, `execute-ddl`, `execute-script`; `jms` and `vm` `publish-consume`, `consume`; `anypoint-mq:consume`; `sftp` and `file` `read`, `write`, `list`, `copy`, `move`, `delete`, `rename`, `create-directory`. Publishes (`producer.send`): `jms`, `vm` and `anypoint-mq` `publish`.

## Capabilities

### New Capabilities

- `automatic-events`

### Modified Capabilities

- None: the operations and the scope behave as before.

## Impact

New classes for the registration, the pipeline listener and the call interceptor; what `LogOperations` loads at initialise moves to a class both use. `META-INF/org/mule/runtime/core/config/registry-bootstrap.properties` in the jar. Unit and MUnit tests (a separate MUnit execution for each set of properties), README, `docs/architecture.md`, `docs/performance.md`, ADR 10, the contract pin. No new dependency. Nothing changes for an application that sets none of the properties.

## Out of scope

- Automatic `internal` and `error` events; DEBUG extras on automatic events (SW-333 decides how DEBUG is asked for).
- Replacing `log` or `log-request`: business fields, `eventName`, `processStage` and the application's attributes stay theirs.
- The summary line (SW-331). A marker that tells automatic events from hand-written ones.
- A response status other than `vars.httpStatus`; connectors outside the list.

## Implicit requirements

- Errors and invalid input: a wrong property value stops the deployment; nothing an automatic event does fails or changes a flow.
- Limits: the bounded maps of flow starts and business keys are reused; the scopes running and the executions that logged their end are held in bounded memory too.
- Repetition and idempotency: at most one start and one end per execution of a flow's source; each attempt of a retried call has its own events.
- Concurrency: one interceptor instance serves many executions, so it keeps no per-call state in fields.
- Security: the same data policy and floor as the operations; nothing reads the payload.
- Logs and observability: this is the product; the deployment line says what is on.

## Known limits (stated in the README)

- The registration is not documented by MuleSoft: a runtime upgrade may stop loading it with no error; the sign is the missing deployment line. This repository's tests run it on Mule CE 4.9.0 only.
- APIkit: a start logged in an implementation flow does not count for the listener flow, so the request has two starts, and that key is not on the automatic end. Log the start in the flow of the listener, as the contract already asks for the key.
- A start logged only in a flow or sub-flow reached by `flow-ref` is duplicated. A `log` start in a rarely taken branch of the flow leaves the other executions with no start.
- An end logged in an `async` block after the flow ended duplicates the automatic one.
- An `on-error-continue` that sets no status reads as `success`.
- A failure of the listener's response expression and a client that disconnects are not seen. On a failed flow that started `async`, the duration includes that work.
- An application that disables `PIPELINE-MESSAGE` notifications gets no flow events, with no warning.
- Mule calls the listener on the flow's thread, the start on the HTTP I/O thread: the event is built and masked there. Use an asynchronous appender; the cost is measured in `docs/performance.md`.
- Mule 4.11: verified locally only (CloudHub 2.0 rejects it). API Manager autodiscovery with automatic events: not verified.

Not yet verified, and a build task stops for the owner if it fails: loading the data policy from the registered object, and its sharing the extension's in-memory state with the operations.

## Decided with the owner (2026-12-05)

In 1.0.0, off by default; CloudHub 2.0 on 4.9 LTS and 4.13 Edge is enough, 4.11 stays local; autodiscovery stays listed as not verified; no automatic duplicate of a hand-written start, end or scoped call.

## Open questions for G1

1. Duplicates. "A flow with a hand-written start or end gets no automatic event" would let one shared error handler that logs `server.end` switch off almost every flow, successful requests included. Instead: the start is left out for a flow that logs its own start (read at deployment through a runtime annotation that is not public API), and the end only for an execution that logged one. Recommended: yes.
2. APIkit keeps the limit above instead of the connector following the router's dispatch (not tested, and one resource's hand-written start would silence the start of every resource). Recommended: yes.
3. Levels: INFO, ERROR for a failed call or a flow its error left; no level property, the logger categories turn them off. Recommended: yes.
4. `server.*` only for `http:listener`; an `on-error-continue` with no status is a `success`. Recommended: yes.

A business key of the application's own needs no change: log the start with it, and the flow keeps the automatic end and call events.

## Documentation

`README.md`, `docs/architecture.md`, `docs/performance.md`, `docs/adr/0010`. After merge: vault `10-personal/projects/mulesoft/tenavu/_index.md` and `reference/contrato.md`.
