# Tasks

- [x] 1. Move the contract pin to the merged SW-327 commit, copy files and teach `TracePointVectorsTest` the rules `outcome_category`, `business_key` and `business_key_sent`. Proves: "Vectors" (`TracePointVectorsTest`, unit), after tasks 3, 5 and 6.
- [x] 2. `tenavu.api.layer` and `tenavu.business_key.adopt` in `Settings`, the layer on every event. Proves: "Layer set" (`business-trail-suite.xml`, integration), "No layer" (`LogEventTest`, unit), "Wrong layer", "Wrong value" (`SettingsTest`, unit; deployment in `src/it/fail-layer`).
- [x] 3. The value rule, the maps and the parameter. Proves: "Carried to later events", "Caller of a referenced flow", "Start without a key in a referenced flow", "Start below the level" (`business-trail-suite.xml`, integration); "Card number", "Unusable key", "Given too late" (`LogEventTest`, unit); "Ended executions do not evict a live one", "End in a referenced flow", "Bounded" (`BusinessKeysTest`, unit).
- [x] 4. Adoption on `server.start` and `consumer.start`. Proves: "HTTP hop", "JMS hop", "VM hop" (`business-trail-suite.xml`, integration), "Own value wins, or the received one", "Key already held", "Second start without a key", "Not adoptable", "Experience layer" (`TracePointFieldsTest`, unit).
- [x] 5. The two functions. Proves: "Sent" (`business-trail-suite.xml`, integration), "Nothing to send" (`TraceFunctionsTest`, unit).
- [x] 6. Outcome category and `outcomeCategory`. Proves: "Rejected request and timeout", "Success", "Wrong category" (`TracePointFieldsTest`, unit).
- [x] 7. Public names: "Names in the schema" (`SchemaIT`, integration, with the type of `businessKey`), "Visible parameters" (`SchemaIT`).
- [x] 8. README, `docs/architecture.md`, `docs/performance.md` (with the limits of the key maps); `mvn clean verify`, `openspec validate --all --strict`, `scripts/contract-files.sh check`.
