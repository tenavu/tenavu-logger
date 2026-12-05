# Tasks

- [ ] 1. Contract `tenavu.summary` merged in `tenavu-contract`; pin its commit (`scripts/contract-files.sh check`).
- [ ] 2. Recording and bounds. Proves: "Twenty five", "Repeated stage", "Long peer name", "Released", "Ends that never come", "Recording fails" (`SummaryTest`, unit), "Wrong value" (`SettingsTest`, unit).
- [ ] 3. The field, its drop and masking. Proves: "Large content", "Still too large", "Own attribute", "Secret in a peer name" (`LogEventTest`, unit).
- [ ] 4. Operations, scope and automatic events record and the end carries it. Proves: "Hand-written end", "Nothing to say", "No start", "Private flow and scatter-gather", "After the end", "Second start", "HTTP and database", "Failed call", "Calls at WARN", "Stage below the level" (`summary-suite.xml`, MUnit), "Automatic end", "Wrapped once", "Handled error" (`automatic-calls-suite.xml`, MUnit), "Off" (`SummaryTest`, unit, and `summary-off` MUnit execution).
- [ ] 5. README, `docs/architecture.md`, a bench case and memory measure in `docs/performance.md`; `mvn clean verify` (also with an empty cache if a dependency changes), `openspec validate --all --strict`.
