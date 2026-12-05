# Tasks

- [ ] 1. Contract: the properties, matching, the extra line, `tenavu.debug_session`, the category, limits; schema and vectors; pin its commit (`scripts/contract-files.sh check`).
- [ ] 2. Properties and limits. Proves: "Missing expiry", "Too far", "Past expiry", "Too many values", "Not set" (`SettingsTest`, unit).
- [ ] 3. Matching and the extra line. Proves: "Business key", "Correlation id", "Client id", "No start", "Later match", "Expires while running", "Line cap" (unit), "Below the level", "Already at DEBUG", "Nothing to add", "Other request", "Payload off", "Floor holds", "Automatic events", "Reading fails" (`debug-session` invoker app, MUnit, and unit).
- [ ] 4. README, `docs/architecture.md`, a bench case in `docs/performance.md`; `mvn clean verify`, `openspec validate --all --strict`.
