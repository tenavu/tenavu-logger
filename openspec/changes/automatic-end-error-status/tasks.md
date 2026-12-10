## 1. Contract

- [ ] 1.1 Move `src/test/resources/contract/commit` to the merged contract change; verify with
  `scripts/contract-files.sh update` then `check` and `CompositeCauseVectorsTest`

## 2. Automatic end

- [ ] 2.1 Read `vars.tenavuErrorStatus` in `AutomaticFlows.derivedEnd`, with new unit tests in
  `AutomaticFlowsTest` for "Status of a handled error", "Handled in a called flow", "No error left",
  "Unusable value", "No status", "Error propagated" and "Request and answer"
- [ ] 2.2 On Mule CE, with the built connector, run the three-layer example of
  `tenavu/tenavu-examples` (tenavu-errors, `on-error-propagate`): the 404 scenario ends with status
  404, `not_found` and `business` ("Status of a handled error"; at the experience layer the error
  comes from the APIkit implementation flow, "Handled in a called flow"), the 409 one with 409 and
  `business`. Evidence in the pull request and `docs/testing.md`
- [ ] 2.3 `mvn clean verify` and `openspec validate --all --strict`

## 3. Documentation

- [ ] 3.1 `README.md`, `docs/limits.md`, `docs/testing.md`
