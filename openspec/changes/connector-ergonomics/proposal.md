# Proposal

## Why

The owner reviewed the connector the way a Mule developer meets it: add it, open Studio, see what it does. Fields that take a fixed set of values (`level`, `tracePoint`, `outcomeCategory`) are free text, so the developer has to guess them. The fields that are free have no example, and `outcome` and `outcomeCategory` are not told apart. What every application must set (`tenavu.environment.name`) lives only in a properties file, where a Mule connector puts it in a global configuration element. `log-to-target` does not say what it returns. The README holds what a developer needs next to what a maintainer needs (tests, limits, verified runtimes), and the first is hard to find.

## What Changes

- The four fields with a fixed set of values offer it as a list in Studio (a value provider), and keep their values (`server.start`, `INFO`, `business`): no XML value changes.
- Every free field gets an example in its help text; `processStage`, `outcome`, `eventName` and `loggerCategory` show a value in snake_case or in the form of the logger name.
- A global configuration element `tenavu-logger:config` shows the settings a company or an application sets: `environmentName` (`${tenavu.environment.name}`), `serviceVersion`, `apiLayer`, and the others of the properties table, each with an example. The `tenavu.*` properties stay valid, and a field the element leaves out takes its property.
- `log-to-target` becomes `log-json`. Nothing else about it changes (`target` and `targetValue` as in any Mule operation).
- The README becomes the developer's page: what the connector does, how to use it, the fields with an example column, which fields it fills by itself, and its bundled libraries. Tests, verified runtimes, limits and the architecture move to `docs/`.

## Capabilities

### New Capabilities

- `connector-config`: the global element, its fields, their defaults and how it meets the properties, and the lists and examples of the operations' fields.

### Modified Capabilities

- `log-operation`: the operation is `log-json`, not `log-to-target`; it returns null while the settings cannot be used; the policy is still not configured by the element.
- `outbound-request-logging`: no size or media type on `client.start` when the call builds its own body.

## Impact

`TenavuLoggerExtension` (a configuration), `LogOperations` and the scope (parameter annotations, the rename), `Shared` and `AutomaticRegistration` (where the settings come from), the `src/it` applications and MUnit suites that name `log-to-target`, the other specs that mention it (`debug-session`, `log-categories`, `trace-point-context`, `automatic-events`, `business-trail`, `execution-summary`: wording only, in the implementation change; `log-operation` "Policy loading" no longer says there is no configuration element, in its delta), README, `docs/`, the tenavu-examples application.

## Out of scope

- A default for `target`: Mule gives it none; without it the result replaces the payload, as in every operation.
- A new field, a new trace point, a change to the event or to the contract.
- Changing the XML values of an existing field.
- Publishing: nothing goes to Maven Central; the version stays `1.0.0-SNAPSHOT`.

## Open questions

1. Answered by the spike (design.md): the automatic events can read an element they do not reference, at the first event and not at deployment; the element is recommended, not required.
2. Open: whether Studio shows a value provider as a list that still takes an expression or another text. The model says the lists are open; the owner checks the editor.

## Implicit requirements

- **Errors and invalid input:** a wrong property fails the deployment, as before. A wrong or disagreeing value of the element is warned about once at the first use, naming the field or the property, and nothing is written; two elements fail the deployment.
- **Limits:** none added.
- **Repetition and idempotency:** one load for each application, one warning for each text.
- **Concurrency:** the element is read at the first use, under a lock, and kept; an element that cannot be read is read again at the next use.
- **Security:** `hashKey` is not a field of the element: it stays a secure property (`secure::tenavu.policy.hash_key`), so a key is never in the XML. No warning quotes a value.
- **Logs and observability:** a line at deployment says whether the settings come from the element or from the properties.

## Documentation

README, `docs/` (a new `docs/testing.md` and `docs/limits.md`, `docs/architecture.md`), ADR 1 (the policy stays on the classpath; only the settings move to the element), the tenavu-examples README, the audit note.
