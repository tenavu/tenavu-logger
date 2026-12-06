## 1. Move the policy package

- [ ] 1.1 Rename `com.tenavu.logger.policy` to `com.tenavu.logger.internal.policy` in main and test, with every import and `package-info`. Verify: `mvn clean verify` passes unchanged; "The policies still load" and "An unusable policy file": `ContractVectorsTest`, `PolicyLoadingTest`, `ShippedPackTest`, `EmittedLineIT`.
- [ ] 1.2 `docs/architecture.md`: the table of `policy/` under the new path, with no mention of an API. Verify: a read of the file.

## 2. Check the public types

- [ ] 2.1 A test over `target/classes` that fails for a public top-level type outside `com.tenavu.logger.internal` other than the four allowed. "A new public type outside internal", "Package-private types": `PublicTypesTest`, shown to fail first on a temporary public class.

## 3. Checks

- [ ] 3.1 `mvn clean verify` and `openspec validate --all --strict` pass, and `mvn clean verify -Pintegration` still passes.
