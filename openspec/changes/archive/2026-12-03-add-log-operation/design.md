# Design

## Context

Measured in a throwaway extension on 2026-12-03 (Mule CE 4.9.0, MUnit embedded; brain vault, `10-personal/projects/mulesoft/tenavu/evidence/spike-extensao-tenavu-log-2026-12-03.md`): `initialise()` runs once per operation element; an operation that returns a value replaces the payload without `target` and a void one has no `target`; a Java value given to an `InputStream` parameter arrives serialised; a `Map` parameter turns decimals into `double`; `trace_id` and `span_id` are not in the MDC.

## Goals / Non-Goals

**Goals:** the operations on the existing engine, built and tested by `mvn clean verify`.
**Non-Goals:** see proposal.md "Out of scope".

## Decisions

### Company files through the application class loader

`MuleContext.getExecutionClassLoader()` (decided on 2026-12-02 after the spikes; ADR 1 gets it). It is the only way found without `sharedLibraries`, and it is internal API (`mule-core`, provided): every new runtime version needs the company-jar test.

### One policy per application

`initialise()` runs per element, so the loaded data policy, and nothing else, is cached by application class loader: loading is atomic per key, the key is weak and the value does not refer to it. Rejected: loading per element (the policy's one-time warnings would repeat) and a configuration element (ADR 1).

### Names

Namespace set explicitly (`http://tenavu.com/schema/mule/tenavu-logger`), so a mulesoft.org one is not published by default. `level` and `tracePoint` are strings, not enums, so a bad value is the operation's to handle. `attributes` keeps the OpenTelemetry word, although a Mule message has attributes too.

### Parameter types

`content` and `payload` are `TypedValue<Object>`, not `@Content` (an omitted content parameter would take the payload) and not `InputStream` (Java values arrive serialised). The media type decides before the Java class, with its charset: JSON and `+json` to `maskJson`, `application/java` to `mask`, `text/plain` as a string, anything else `[REDACTED]`. A stream that is not a cursor (non-repeatable) is not touched. A JSON or text source is read up to 1 MiB: past the 7168-byte event it would be dropped anyway, after a parse on the flow's thread.

`attributes` is a `Map`: Mule hands decimals over as `double`, so a long decimal can arrive already rounded (`0.10000000000000000000001` became `0.1` in the spike). The README says to pass exact numbers as strings.

### One masking pass over the top level

`message`, the flow name, the four optional fields and the attributes go together through `maskAttributes`; keys are checked before it and values against the schema after it. Warnings name a key only when `maskAttributes` leaves it unchanged as a `body`.

### Context

Properties (`app.name`, `tenavu.*`, `secure::...`) through an injected `ConfigurationProperties`, read by each element at initialisation; the `secure::` lookup order is covered by `PoliciesTest`. Correlation id from `CorrelationInfo`, flow name from `ComponentLocation.getRootContainerName()`, application name from the property `app.name`: all public API.

### Build

No parent POM: `mule-extensions-maven-plugin` with the annotation processor, the `Target-Java-Release-Version` manifest entry and `mule.version` 4.9.0. Public repositories only. Three levels of tests, all in `mvn clean verify`:

- MUnit suites in `src/test/munit`, on CE 4.9.0 with MUnit 3.4.0, writing `tenavu.logger` to a file;
- a failsafe test that validates each line of that file against the pinned schema, and fails when the file is missing or holds fewer lines than the suites write;
- `maven-invoker-plugin` projects in `src/it`, real applications against the installed connector: the company jar (a module of its own there), the hash key, and each failed deployment (`invoker.buildResult=failure`, a verify script that looks for the file or property name). Rejected: a test jar in the module's own classpath, which does not have the application's isolation, and a manual run.

## Risks / Trade-offs

- A suite folder that is not copied only warns "no MUnit suites found" and the build is green: the build must be shown to fail without it.
- The invoker projects are not proven yet: the spike used projects of its own and one local repository.
- MUnit initialises lazily, so "fails the deployment" is shown at suite build; the eager deploy is checked on CloudHub (open question 5).
- A runtime patch could change what the internal class loader sees; the deployment log line about `tenavu/policy.yaml` makes a silent fall to the defaults visible. Verified runtimes are listed in the README.
- A logger in a sub-flow reports the sub-flow, not the caller.
- The line may carry logging variables after it on CloudHub 2.0 (spike of 2026-12-02): documented, not solved.
