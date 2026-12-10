## 1. Contract

- [ ] 1.1 Move `src/test/resources/contract/commit` to the merged contract change; verify with
  `scripts/contract-files.sh update` then `check`

## 2. Automatic end

- [ ] 2.1 Test and read `vars.tenavuErrorStatus` in `AutomaticFlows.derivedEnd`; scenarios "Status of
  a handled error", "No error left", "Unusable value" in `AutomaticFlowsTest` (unit)
- [ ] 2.2 Scenario "Status of a handled error" on Mule CE: an HTTP flow whose global
  `on-error-propagate` sets the variable, in an MUnit suite (integration)
- [ ] 2.3 "Request and answer" and "No status" keep their tests (`AutomaticFlowsTest`); `mvn clean
  verify` and `openspec validate --all --strict`

## 3. Documentation

- [ ] 3.1 `README.md`: the status of an automatic end
