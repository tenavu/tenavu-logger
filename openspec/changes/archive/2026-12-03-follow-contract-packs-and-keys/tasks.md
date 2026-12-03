## 1. Contract pin

- [x] 1.1 Move the pin to `7ea0aac`, copy `vectors/packs/` in `scripts/contract-files.sh` and update the copies. The script also fails when the commit has a folder under `vectors/` that it neither copies nor names as excluded (`errors`). Verify: `scripts/contract-files.sh check <tenavu-contract>` is ok, and fails with `packs` dropped from the copied folders.
- [x] 1.2 The vector runner supports `attributes` (through `maskAttributes`, maps only), `company_packs` and the `packs` kind; it dispatches on `kind` and fails on any other. "All vectors pass" and "A case does not match": `ContractVectorsTest` (integration); a pack case with the wrong expectation fails naming its id.

## 2. Company packs

- [x] 2.1 Reject `detectors` in a listed company pack; remove the malformed-detector rows of `invalidPacks` and the `regex: '('` case (with its javadoc), which the new rule makes meaningless. `PolicyLoadingTest.validFilesPassBothTheLoaderAndTheSchema` then loads a names-only company pack and gives a `uk`-named pack with detectors to the schema only. "Company pack with a pattern", "Empty detectors", "Unlisted pack with a pattern": `PolicyLoadingTest` (unit).
- [x] 2.2 `ACME_PACK` of `PolicyLayersTest` becomes names only. "Company pack", "Company rules beside uk": `PolicyLayersTest` (unit). "Pack not turned on": `ContractVectorsTest`.
- [x] 2.3 Move both pattern lists (unbounded and bounded) from `PolicyLoadingTest` to a new `ShippedPackTest`, calling `Repetitions` directly. "Unbounded repetition in a shipped pack", "Unbounded back reference", "Comments mode": `ShippedPackTest` (unit), which also runs the check over every pattern of the shipped pack; loading it is covered by `ContractVectorsTest`.
- [x] 2.4 "Company pack without a hyphen": `PolicyLoadingTest` and `PolicyLayersTest`; "Unlisted pack without a hyphen": `PolicyLayersTest`; the existing tests still pass (unit).

## 3. Attributes

- [x] 3.1 Exact envelope keys. "Envelope fields untouched", "Other service and severity keys", "Card number as an envelope key", "Object under an envelope key": `OutsideContentTest` (unit); `onlySingleValuesOfAcceptedTypesPassUnderEnvelopeKeys` uses exact envelope keys.
- [x] 3.2 Floor names by the last segment. "Last segment", "Floor name elsewhere in the key", "Card number and floor name in one key", "Floor name as a key": `OutsideContentTest` (unit).
- [x] 3.3 "Strict mode and body", "Rules and allow ignored", "Hash without a key warns once", "Allow by path": the existing tests in `OutsideContentTest` (first two) and `MaskingTest` still pass (unit).

## 4. Documentation

- [x] 4.1 README (contract link, company packs, limits), `docs/architecture.md`, and the contract heading cited by ADR 3, the `PolicyLoader` javadoc and the header of `PolicyLayersTest`. Verify: no `5a53061`, `severity_*`, `service.*` or "Country packs" claim is left in them, and the README no longer calls key collisions open nor tells readers to review company patterns.
- [x] 4.2 `mvn clean verify` and `openspec validate --all --strict` pass.
