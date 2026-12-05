# Tasks

- [x] 1. Contract "Automatic events" merged in `tenavu-contract`; pin its commit (`scripts/contract-files.sh check`).
- [x] 2. Properties and shared state. Proves: "Wrong value", "Unknown name" (`SettingsTest`, unit).
- [x] 3. Registration; first prove policy loading and shared state from the registered object, or stop for the owner. Proves (MUnit, one execution per property set, an app with no element): "Nothing set", "Dependency only", "Company policy" (`automatic-registration` suites); "No environment name", "Policy broken" (`AutomaticRegistrationTest`, unit, on the registered object's `initialise()`).
- [x] 4. Flow events. Proves: "Called flows", "Excluded", "Scheduler", "Request and answer", "No status", "Error handled", "Error swallowed", "Error propagated", "Adopted", "Experience layer" (`automatic-flows-suite.xml`, MUnit), "Released" (`AutomaticFlowsTest`, unit), "Writing fails" (`AutomaticFlowsTest`, unit).
- [x] 5. Hand-written points. Proves: "Start by hand", "Start in a called flow", "Router rejects", "Branch not taken", "Expression", "Shared error handler", "End in a private flow", "Business step only" (`automatic-flows-suite.xml`, MUnit), "APIkit" (`automatic-apikit-suite.xml`, MUnit, `mule-apikit-module` in test scope).
- [x] 6. Call events. Proves: "Call fails", "Publish", "Retried", "Not a call", "Left out", "Database error", "File name", "Target", "Named and not named", "Inside the scope", "After the scope" (`automatic-calls-suite.xml`, MUnit), "Writing fails" (`AutomaticCallsTest`, unit).
- [x] 7. README, `docs/architecture.md`, `docs/adr/0010`, a bench case and `docs/performance.md`; `mvn clean verify`, `openspec validate --all --strict`.
