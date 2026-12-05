# Proposal

## Why

Today `log-request` fills `http.response.status_code` only after a successful HTTP call and reads no other connector's result, because after `file:write`, `sftp:write` or `jms:publish` the message still carries the previous call's attributes (measured on CE 4.9.0). The SW-335 spike (2026-12-05, CE 4.9.0) showed that each connector's own result or error holds more, at a few nanoseconds per call: the status of a failed HTTP call, the SOAP fault code, the DB operation, SQLSTATE, vendor code and affected rows, the JMS message consumed, the size of a file read. It also showed that some of what they hold leaks data (a DB exception repeats the row, a fault reason, JMS user properties, a file name), and that the operation's declared output attributes type, read once per scope from the extension model, tells whether the attributes after the call are the call's own (SW-337).

"Contract" means `tenavu/tenavu-contract` `docs/contract.md`, `schemas/log-event.schema.json` and `vectors/` as amended by [tenavu-contract#16](https://github.com/tenavu/tenavu-contract/pull/16): section 1 "Fields per connector", "What a call's fields NEVER carry", the `error` row, "The fields" and "DEBUG", and the vectors `trace-points/call-fields.json`.

## What Changes

- `log-request` adds the contract's fields per connector to `client.start` and `client.end`: `rpc.system.name`, `db.operation.name` and, for a `jms` `consume`, `messaging.system.name` before the call; after it, for `http` the status also on a failure, for `wsc` the transport status or the fault code and subcode, for `db` the SQLSTATE, vendor code and affected rows, for `jms` `consume` the destination, message id, redelivered flag and delivery count, for `file` and `sftp` `read` the size.
- The freshness rule: at the scope's first execution, with the operation it wraps, the scope reads that operation's declared output attributes type from the extension model (`MuleContext.getExtensionManager()`), once. Void: the attributes after the call are never read. A class: they are read only when their class, or a superclass, has that name. A type with no class (JMS `consume`): only when they are another object than before the call, which needs the attributes before it. A failed lookup: as today, only `http`'s attributes are read.
- `log-request` gains the parameter `messageAttributes` (Advanced tab, default `#[attributes]`), the name `log` and `log-to-target` already use: the attributes before the call, for the identity check.
- On `error`, `exception.message` and, at DEBUG, `exception.stacktrace` are left out for an error whose namespace is `DB` or whose type is `WSC:SOAP_FAULT`.
- An entry of `attributes` with the key `db.query.text`, or `file.path`, `file.name` or `file.directory` on an event written at INFO or above, is left out with the warning the "Attributes" requirement states, because the schema rejects it.
- The contract pin moves to the merged commit of tenavu-contract#16, and the new `call` vectors run.
- MUnit suites per connector on embedded backends: HTTP (the application's own listener), SOAP served by a listener of the test application, H2, the ActiveMQ `vm://` broker, Apache MINA SSHD for SFTP, and the local file system.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `outbound-request-logging`: "Response fields" becomes the fields per connector, with the freshness rule; "Parameters of the scope" gains `messageAttributes`; new requirements "Attributes of the call", "Fields per connector" (which also reads the error), "Never in the fields" and "Several operations in one scope".
- `trace-point-context`: "Error point" and "DEBUG details" leave `exception.message` and `exception.stacktrace` out for a `DB` error or a SOAP fault.
- `log-operation`: "Attributes" leaves out the never keys.

## Impact

`CallFields` (the fields per connector, from the result and from the error), `Wrapped` and `CallFields.Target` (the operation's name and its attributes rule), `LogOperations` (the extension manager lookup once per scope, the new parameter), `OutboundCall` (the error and the attributes before the call reach `CallFields`), `TracePointFields` (the `error` point), `LogEvent.accept` (the new keys' types and the never keys). Test-only dependencies in `pom.xml` for the MUnit run: the DB connector 1.16.0 with H2, the JMS connector with ActiveMQ, the Web Service Consumer 2.1.4, the SFTP connector with Apache MINA SSHD (the newest public DB 1.16.3 and WSC 2.2.4 do not deploy on CE 4.9.0). No runtime dependency is added: `MuleContext` and `mule-core` are already `provided`. README, `docs/architecture.md`, `docs/performance.md` (the per-call reads).

## Out of scope

- `db.system.name`, SOAP `rpc.service` and `rpc.method`, and the destination and id of a JMS publish: nothing in the result or the error carries them (contract §1).
- `anypoint-mq`, `amqp`, `vm`, `kafka`, `ibm-mq`, `email` and the other connectors, and `jms:publish-consume`: the contract's table names none of their fields.
- Reading the DB result of a `select` (row count) or any payload at INFO.
- Mule 4.10, 4.11, CloudHub, EE, other databases, JMS 2.x and other brokers: not measured; listed under the README's "Not verified".
- `tenavu-examples`: a follow-up pull request only if Bruno wants the examples to show the new fields.

## Implicit requirements

- Errors and invalid input: a getter that throws, a missing class, a model that cannot be read or a value of another type leaves that field out with the warning "Context never fails the flow" states, never failing the call or changing its result or error (requirement "Logging does not change the call", unchanged).
- Limits: the cause chain is walked at most 64 deep, as `passedOn` does; the model lookup runs once per scope; the per-call cost stays a few nanoseconds (identity and class checks), checked in `docs/performance.md`.
- Repetition and idempotency: n/a: each execution reads its own result or error; a retried call writes its own pair of events, as before.
- Concurrency: the per-scope cache is the existing `ConcurrentHashMap` of targets; the lookup may run twice on a race and gives the same answer.
- Security: the never rules of the contract (requirement "Never in the fields"); no exception message, statement, fault reason or detail, user property or path is read into an event.
- Logs and observability: this is the product; the warnings follow "Warnings" of `log-operation`.

## Open questions

1. A scope that wraps several operations: the scope resolves the first one only, so the result or error of a later call could be taken as the first one's (two `http:request`: the second's status passes the first's class check), against contract §1 "NEVER guessed or taken from another call". Recommended, and written as requirement "Several operations in one scope" for you to confirm: when the scope wraps more than one operation of the contract's connectors (`http`, `wsc`, `db`, `jms`, `file`, `sftp`), write only the fields known before the call and warn once, naming `log-request`; other processors (`validation`, `json`, `os`, `ee`) do not count. Alternatives: read by the first operation's rule anyway (with the risk above); or write no warning.
2. The new parameter's name and place: `messageAttributes`, Advanced tab, default `#[attributes]`, as on `log`. Recommended: that. Alternative: no parameter, and JMS `consume`'s attributes read whenever its declared type is not void (it never leaves an earlier call's attributes in the spike), against the card's identity rule.

## Documentation

`README.md` (the fields of `log-request` per connector, the new parameter, the never rules, the pinned contract commit and copied vectors, "Not verified"), `docs/architecture.md` (the model lookup and the per-connector reads), `docs/performance.md` (the per-call reads, from the spike's figures), and a new `docs/adr/0009-declared-attributes-type.md`: the extension model through `MuleContext.getExtensionManager()` is internal API (`mule-core`, provided, `MuleContext` deprecated), as ADR 1's class loader is; every new runtime version needs the lookup checked, and a failure falls back to reading `http` only. After merge, in the brain vault: `10-personal/projects/mulesoft/tenavu/_index.md`, `reference/contrato.md` and the SW-335 evidence note's "Decisão".
