## 1. Contract pin

- [x] 1.1 Move the pin to the contract commit with the new rules and copy its files (`scripts/contract-files.sh update`). Verify: `scripts/contract-files.sh check <tenavu-contract>` is ok. "Contract conformance" scenarios: `ContractVectorsTest`, `TracePointVectorsTest`, `CallVectorsTest` (the runner learns `business_key_received` and child errors).

## 2. Detectors

- [x] 2.1 `secret_assignment` in `CoreDetectors`, the single separators in `PanScanner`, the spaced IBAN and phone patterns, mod 97 without spaces. "Secret held as text", "Spaced IBAN and phone", "Single separators in a card number": `ContractVectorsTest` (floor and default vectors) and `MaskingTest` (unit, boundary cases).
- [x] 2.2 A run of last segments as a floor name in the attribute rule. "Floor names over several segments": `ContractVectorsTest` (attributes vectors) and `OutsideContentTest` (`floorNameOverSeveralSegments`).

## 3. Trace points

- [x] 3.1 Child errors of a composite error. "Composite error": `ErrorPointTest` and `CallVectorsTest`.
- [x] 3.2 A received key with a comma. "Folded key": `TracePointFieldsTest` and `TracePointVectorsTest`.

## 4. Checks

- [x] 4.1 `mvn clean verify` and `openspec validate --all --strict` pass.
