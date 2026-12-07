## Why

Maven Central releases cannot be removed or changed, so what 1.0.0 shows as public is a promise. Today `docs/architecture.md` calls `DataPolicy`, `Section`, `Masked` and `PolicyException` "the public API", and they are public classes of a published jar, but nothing in the README, the specs or the contract asks an application to call them: applications use the XML elements, the DataWeave functions, `tenavu.*` properties and the log categories. A Java type left public by accident would then bind every later 1.x version.

## What Changes

- The Java types of the jar are declared **not** an API of 1.0.0. The public surface is the XML names, the DataWeave functions, the `tenavu.*` properties, the logger categories and the event fields (already specified).
- The package `com.tenavu.logger.policy` becomes `com.tenavu.logger.internal.policy`; its public classes stay public only because the connector's own packages need them.
- A test fails when a public top-level type appears outside `com.tenavu.logger.internal`, other than the four a Mule runtime needs by name: the extension class, the operations class, the functions class and the class `registry-bootstrap.properties` names.
- `docs/architecture.md` stops calling the policy classes an API.

## Out of scope

- Moving the four runtime-named classes, the XML names, the function names, the property names, the categories or any event field: unchanged, and already locked by `SchemaIT` and the specs.
- A Java API for company policies: a company still adds a policy as a file on the classpath (`tenavu/policy.yaml`), as before.
- Moving the shipped packs (`/com/tenavu/logger/packs/`) or any resource path.
- Any behaviour change: the change moves code and adds a check.

## Capabilities

### New Capabilities

- `public-surface`: what 1.0.0 promises as public, and the check that keeps Java types out of it.

### Modified Capabilities

none

## Impact

`com.tenavu.logger.policy` (renamed, 19 files), about 48 files that import it (main and test), `docs/architecture.md`, one new test. Nothing is published, and no name an application writes changes.

## Implicit requirements

- Errors and invalid input: n/a: no input changes; a wrong package name fails the build, not a run.
- Limits: n/a.
- Repetition and idempotency: n/a.
- Concurrency: n/a: the move changes no state.
- Security: n/a: nothing is exposed that was not already in the jar; fewer public types is the point.
- Logs and observability: n/a: no event, category or warning changes; the vectors and `EmittedLineIT` prove it.

## Open questions

- Is a Java API for company policies wanted later (for example to test a policy file from a company's own build)? Recommended: no for 1.0.0; a 1.x release can export a small, new package without breaking anything, while a type published now cannot be taken back.

## Documentation

`docs/architecture.md` (the table of `policy/` and its mention of the public API). `README.md` and the specs name no Java type. After merge, the tenavu home note in the brain vault.
