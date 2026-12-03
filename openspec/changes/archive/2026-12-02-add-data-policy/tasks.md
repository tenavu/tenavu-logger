All tests are JUnit unit tests under `src/test/java/` under package `com.tenavu.logger`. `mvn` means Maven 3.9 on Java 17.

## 1. Contract and spikes

- [x] 1.1 Pull request in `tenavu-contract` with the rules of D7 and D9; Bruno approves. **Blocks 3.5 and the shipped-pack rule in 3.3.** Verify: merged (#4, `5a53061`), `scripts/check.py` passes, design.md names the new commit and the spec cites the new text; 2.2 pins its copies to it.
- [x] 1.2 Spikes S1 and S2. Verify: result, command and log in a vault evidence note; design.md updated; a failure goes back to Bruno (D5).

## 2. Module and contract files

- [x] 2.1 Maven module `com.tenavu:tenavu-logger-connector` (D1, D3), `NOTICE`, AGENTS.md Build and Test lines. Verify: `mvn clean verify` succeeds and `mvn dependency:tree` lists only D3's dependencies and what they bring.
- [x] 2.2 Copy `uk.yaml`, schemas and masking vectors with the commit and the comparison script (D4). Verify: the script exits 0, and non-zero after a one-byte edit.

## 3. Engine

- [x] 3.1 Vector runner `ContractVectorsTest`: "All vectors pass" (compares files and case counts with what ran), "A case does not match" (altered fixture fails with its id). Verify: `mvn test`; it fails until 3.2 to 3.4 are done.
- [x] 3.2 Floor, detectors, rules and modes. `ContractVectorsTest`: "Floor cannot be lowered", "Match that fails its check", "Pack not turned on". `MaskingTest`: "Pre-check changes nothing" (one test per condition), "Hash without a key warns once", "Allow by path". Verify: `mvn test`.
- [x] 3.3 Loading, layers and packs. `PolicyLayersTest`: "Application policy file", "No application policy", "Property without a policy", "Diamond extends", "Company pack", "Shipped pack from the module", "Company rules beside uk", "Unlisted pack without a hyphen", "Misspelt mode", "Empty hash key". `PolicyLoadingTest`: "Shadowed uk pack", "Company pack named as a shipped pack", "Company pack without a hyphen", "Missing company policy", "Invalid file" (also rejected by the schema, D3), "Cycle", "Unbounded repetition of a group" (the schema cannot express it). Verify: `mvn test`, and `jar tf` of the built artifact lists `com/tenavu/logger/packs/uk.yaml` and nothing under `tenavu/packs/` (D9).
- [x] 3.4 Inputs, results and failures. `EngineInputTest`: "Same data, both forms", "Number that cannot be read exactly", "More than 50 paths", "Malformed JSON", "Unsupported type", "Unreadable attributes", "Complete on return", "Input after masking", "Concurrent calls". Verify: `mvn clean verify`.
- [x] 3.5 Values outside content and payload (needs 1.1). `OutsideContentTest`: "Secret in an attribute", "Stack trace", "Detectors in effect", "Envelope fields untouched", "Card number as an envelope key", "Object under an envelope key", "Strict mode and body", "Rules and allow ignored", "Floor name as a key", "User id", "User id under hash", "Array attribute", "Number in an array", "Card number as a key". Verify: `mvn clean verify`.

## 4. Documentation

- [x] 4.1 `README.md`, `docs/architecture.md`, `docs/adr/`, with the floor's limits. Verify: every item of the proposal's Documentation section exists and matches the code.
- [x] 4.2 Measure CPU per value with replacement and layers at 200 B, 2 KB and 7168 B; no threshold is specified. Verify: command and numbers recorded in the vault note.

## Workflow follow-up

- Update the vault `_index.md` and archive the change after merge.
- Next changes, in order: the log operation, then the outbound scope.
