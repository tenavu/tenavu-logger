# Tasks

- [x] 1. The logger of an event (class and tests). Proves: "By trace point", "Publish", "Trace point not kept", "Unknown connector", "Own category", "Wrong category" (`CategoriesTest`, unit).
- [x] 2. The operations and the scope write and check levels on it, the payload-size gate included; a test restores the logging configuration instead of setting levels back. Proves: "DEBUG for one connector", "DEBUG for the server", "Target below the level", "Root still sets all", "By trace point" (`log-categories-suite.xml`, integration).
- [x] 3. The `loggerCategory` parameter with no expression. Proves: "Names in the schema", "Visible parameters" (`SchemaIT`), "Expression" (`src/it`); the unchanged scenarios of the modified requirements stay proved by their existing tests (`EventWriterTest`, `OutboundCallTest`, `LogEventTest`, MUnit suites).
- [x] 4. Pin the merged contract commit; README (log4j2 configuration; per-category levels on CloudHub 2.0 listed as not verified), `docs/architecture.md`, a case in `src/bench/EventBenchmark`; `mvn clean verify`, `openspec validate --all --strict`, `scripts/contract-files.sh check`.
