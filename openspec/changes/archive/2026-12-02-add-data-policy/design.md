## Context

The first code of the repository. Behaviour is the contract's; this covers how it is built in plain Java.

**Measured** (spike of 2026-12-02: Java 17.0.21, Apple M5, one thread, simplified PAN scanner, detection only): 0.76 to 0.79 ms of CPU for 7168 bytes (about 9 MB/s), linear, 7 to 8 ms for 64 KB, no pathological case for the core detectors.

**Class loading and deployment failure** (covered by the applications of `src/it`, Mule CE 4.9.0):

- From the extension, the application's own `tenavu/*.yaml` and its properties are readable at initialisation. Files of a company jar are **not** visible to the extension's class loader; they are through the runtime's internal `MuleContext.getExecutionClassLoader()`.
- An `InitialisationException` from the operations class fails the deployment.

## Goals / Non-Goals

**Goals:** a masking engine the later changes call. **Non-goals:** see the proposal.

## Decisions

**D1. One Maven module, packaged as a plain `jar` for now.** The log operation change turns it into a Mule extension. The build needs no MuleSoft repository. Rejected: extension packaging now (an extension with nothing to expose); a separate core artifact (a second published artifact nobody asked for). No parent POM shared with the family (AGENTS.md).

**D2. API shape.** Load once into an immutable policy, from a resource lookup (the classpath, which gives each file's location) and a property lookup; then mask a value or a string and get the result with its paths. The application policy is the resource `tenavu/policy.yaml`, so tests supply it through the lookup.

**D3. Dependencies.** All on Maven Central; exact versions are pinned in the `pom.xml`.

| Dependency | Scope | Why | Rejected |
|---|---|---|---|
| `org.snakeyaml:snakeyaml-engine` | compile | Reads policy and pack files; YAML 1.2, plain data types by default | `org.yaml:snakeyaml` (YAML 1.1 reads `no` and `on` as booleans; object construction must be restricted); Jackson YAML (adds databind) |
| `com.fasterxml.jackson.core:jackson-core` | compile | Streaming JSON that keeps a number's source text, as §2 requires | `jackson-databind` (more than needed); own parser (a security risk) |
| `org.slf4j:slf4j-api` | provided | The engine's warnings; the Mule runtime supplies it | `System.Logger` (bridging to be proven) |
| JUnit 5 | test | The test framework | none needed otherwise |
| `com.networknt:json-schema-validator` | test | Checks fixtures and vector policies against the contract's draft 2020-12 schemas | validating at runtime (a heavier dependency in every application) |

Runtime validation of policy and pack files is therefore written by hand; a test feeds the same invalid fixtures to the schema validator and to the loader and requires both to reject them.

**D4. Contract files are copied, with the commit recorded.** `uk.yaml` into main resources (D9); schemas and masking vectors into test resources; a file names the commit and a script compares the copies with it. Rejected: git submodule (clone friction); download at build time (network-dependent build).

**D5. Policy configuration (decided).** `tenavu/policy.yaml` on the classpath plus the contract's environment properties. Rejected: a global config element (a scope cannot receive it); an element for the operation and a file for the scope (one application could mask two ways). S1 and S2 hold except for company jars: **how the extension reaches them goes to the owner before the log operation** (open question below). The engine takes a resource lookup, so this change does not depend on the answer.

**D6. Where masking runs (decided).** Synchronous in the caller's thread, skipping a detector only when a character it cannot match without is absent, proven by a test per condition. Rejected: executor or appender masking (same CPU; queue, loss and ordering to design; unmasked values held in memory; a returned result needs it anyway). Measure again with replacement and layers.

**D7. Values outside `content` and `payload` (decided; in the contract).** Floor and detectors, never `strict`; `user.id` redacted. Rejected: `strict` redacting them, which blanks every message. The rules are contract §2 "Values outside `content` and `payload`" at `5a53061`. The engine takes those values as one map of key to value, so the caller (the log operation) passes whatever it puts at the top level and the engine skips the envelope fields.

Still open in [contract#3](https://github.com/tenavu/tenavu-contract/issues/3): object keys in `strict` mode and the other gaps it lists. This change adds no behaviour for them.

**D8. Invalid environment values (decided).** An unknown mode fails the load; an empty hash key counts as absent. Rejected: failing on the empty key (an unset secret stops the application); ignoring a bad mode (`strictt` would run weaker than intended).

**D9. Shipped packs cannot be replaced (decided).** A classpath file named as a shipped pack fails the load. A company adds rules in a pack with another name, listed with `uk`. Rejected: the classpath file winning (it can drop the `uk` names and detectors); using the shipped one and ignoring the file (the company's rules vanish silently).

How the two are told apart: the shipped file lives at `com/tenavu/logger/packs/uk.yaml`, which the engine reads through its own class and never through the application's lookup; it never ships anything under `tenavu/packs/`. So whatever the lookup finds at `tenavu/packs/<shipped name>.yaml` came from the application or a dependency.

The rules are contract §2 "Country packs" at `5a53061`, including: a listed company pack whose `name` is a shipped pack's name stops the load, and a pack name without `-` is reserved for shipped packs, so a listed company pack without one stops it too. Both the listed name and the file's `name` need the `-`; the contract does not require the two to be equal, so the engine does not either. The pack schema allows a name without `-`: that rule is the loader's, not the schema's.

## Risks / Trade-offs

- S1 partly failed (company jars) → D5 goes back to Bruno before the log operation.
- The floor is best effort (secrets held as text, glued PAN digits, data as keys) → listed in the README.
- Pack patterns have no linear-time guarantee (contract#3) → documented.
- Vectors cover little of layer merging, `allow` by path and doubles → own tests.

## Migration Plan

Nothing published: rollback is a revert.

## Open Questions

None blocks this change. For the log operation: read company files through the application class loader (no application configuration; internal runtime API) or require the jar in `sharedLibraries` (public mechanism; a file in a jar not shared is not seen). Recommendation: the application class loader.
