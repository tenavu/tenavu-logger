## Why

Every event tenavu-logger writes must pass the contract's data policy first, so the policy is built and proven before anything logs. This is the first of three changes towards tenavu-logger 1.0.

"Contract" means `tenavu/tenavu-contract` `docs/contract.md` at commit `5a53061` (gate 1 was on `f98850b`), with its `schemas/`, `vectors/` and `packs/`.

## What Changes

- The repository's first Maven module: `com.tenavu:tenavu-logger-connector`, package `com.tenavu.logger`, Apache-2.0, Java 17.
- The `data-policy` capability in plain Java (no Mule types): the contract §2 floor, detectors, rules, modes, layers and the `uk` pack.
- The contract's masking vectors run in the tests, from a pinned commit.

## Out of scope

- The log operation: the next change.
- The outbound call scope: the change after that. The original single-change text of both stays in git commit `c08058a`.
- Any Mule extension, XML name or runtime behaviour, apart from a throwaway extension for spikes S1 and S2.
- `tenavu-errors` (including the error table and error vectors, §3) and `tenavu-audit` (§4).
- OTLP export.
- Release workflow and first publication to Maven Central: their own change.
- Closing the gaps in contract §2 "What the floor does not cover" and [tenavu-contract#3](https://github.com/tenavu/tenavu-contract/issues/3).

## Carried to later changes

Not decided or specified here. **Log operation:** event size limit and envelope over it; input size limit; `otel.event.name` pattern and reserved `tenavu.audit`; `EXCEPTION` trace point; test that the MDC is untouched during the call, not only after; non-repeatable streams; payload at TRACE or DEBUG only and `tenavu.payload.enabled`; environment name and `service.version`; result and `target`; levels; accepted input types; invalid parameters; XML names; Mule extension packaging, minimum runtime 4.9.0 and its spikes; logging variables appended after the message (measured on CloudHub 2.0 with Mule 4.13.2 Edge, not 4.9 LTS). **Scope:** duration field (`tenavu.duration_ms`, needs a contract change) and behaviour when the wrapped call fails.

## Capabilities

### New Capabilities

- `data-policy`: loading the policy layers, masking values and proving conformance to the contract.

### Modified Capabilities

None.

## Impact

- First `pom.xml`, Java package and test suite; `AGENTS.md` Build and Test lines.
- The contract change it needed is merged: [tenavu-contract#4](https://github.com/tenavu/tenavu-contract/pull/4), `5a53061`.
- Nothing is published and there are no consumers.

## Decisions (Bruno, 2026-12-02)

- Q1: artifact `com.tenavu:tenavu-logger-connector`, Java package `com.tenavu.logger`.
- Q2: application policy in the classpath file `tenavu/policy.yaml`, plus the contract's environment properties.
- Q3: synchronous masking with a trigger-character pre-check.
- Q4: floor and detectors on `body`, `exception.message`, `user.id` and top-level attributes, never `strict`; `user.id` redacted. Goes into the contract.
- Q5: an invalid `tenavu.policy.mode` fails the load; an empty hash key counts as absent.
- Q6: a classpath file with the name of a shipped pack (`tenavu/packs/uk.yaml`) fails the load; the shipped pack cannot be replaced.
- Q7: release and first publication are not in this change.

After gate 1, the contract change merged as `5a53061` and says more than the two sentences of design.md D7 and D9: Q4 also covers `exception.stacktrace` and every other top-level attribute, with excluded envelope fields and rules for arrays and keys; Q6 also stops a listed company pack named as a shipped one; and a company pack name must have a `-`. The spec follows the merged text.

No open question remains; spikes S1 and S2 are in `design.md`.

## Implicit requirements

- **Errors and invalid input:** unloadable policy, invalid mode, a classpath file or company pack named as a shipped pack, or a listed company pack without `-` fails the load; masking failures fail closed.
- **Limits:** at most 50 masked paths. Input size: carried to the log operation. No time budget for pack patterns (contract#3).
- **Repetition and idempotency:** masking applies once and does not change the caller's input.
- **Concurrency:** one loaded policy serves concurrent calls.
- **Security:** the whole capability. Best effort, with the limits the contract states.
- **Logs and observability:** the engine's own warnings carry no values. Metrics and traces: out of scope.

## Documentation

- Repository: `README.md` (what exists so far and the floor's limits), `docs/architecture.md`, `docs/adr/` (policy file location, synchronous masking, shipped packs), `AGENTS.md` (Build and Test lines), `NOTICE`.
- Vault `10-personal/projects/mulesoft/tenavu/`: evidence note for the spikes; `_index.md` status; ADR-003 gets a line for the contract change.
- `tenavu-contract`: done in its own pull request (#4).
