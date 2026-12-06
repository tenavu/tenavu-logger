## Context

The jar holds public classes in `com.tenavu.logger` (4 needed by name: `TenavuLoggerExtension`, `LogOperations`, `TraceFunctions`, `AutomaticRegistration`, which `registry-bootstrap.properties` names) and in `com.tenavu.logger.policy` (`DataPolicy`, `Section`, `Masked`, `PolicyException`, plus package-private helpers). The policy classes are public because `com.tenavu.logger` calls them across packages, not because anyone outside was meant to. A Mule extension exports no package unless it says so, and this one says nothing (`exportedPackages` is empty in the `mule-artifact.json` of the built plugin), so applications cannot reach them; only a build that puts the jar on its compile path could.

## Decision

Three options for 1.0.0:

1. **No Java API; policy classes in `internal.policy`** (chosen). Nothing to keep stable but names an application writes, which the specs already lock. A later release can add an exported package.
2. **A small exported policy API** (`DataPolicy`, `Section`, `Masked`). Nothing needs it today, and every signature becomes a promise (a record's components, an enum's constants).
3. **Leave it.** The public classes stay public with no statement, and a later rename is a breaking change by accident.

Chosen: 1. The move is mechanical (package and imports), done by an IDE or `sed`, with no behaviour change; the check is a test over the compiled classes (`target/classes`) listing public top-level types and failing for any outside `internal` that is not one of the four.

Resource paths do not move: the shipped packs stay at `/com/tenavu/logger/packs/` and a company policy at `tenavu/policy.yaml`, so no loaded file changes.
