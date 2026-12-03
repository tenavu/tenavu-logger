## Why

The contract changed after the engine was built (`tenavu-contract` PRs #5 and #6). The engine must follow it before anything is published.

"Contract" means `tenavu/tenavu-contract` `docs/contract.md` at commit `7ea0aac`, with its `schemas/`, `vectors/` and `packs/`.

## What Changes

- **BREAKING** A listed company pack with a `detectors` key, even an empty one, fails the load. Only the shipped `uk` pack and the core have patterns.
- Only `severity_text`, `severity_number`, `service.name` and `service.version` pass whole, instead of every `severity_*` and `service.*` key.
- A top-level attribute whose key is a floor name by its last dot-separated segment (`service.token`, `http.request.header.authorization`) is removed.
- The build also checks the shipped pack's patterns, the only pack patterns left; the loader keeps its checks.
- The pinned contract commit moves to `7ea0aac`; the build also runs the pack loading vectors and the masking vectors with attributes and company packs.

## Out of scope

- The log operation, including the event size limit and the envelope over it (contract §1 "Size").
- The error table vectors.
- Anything the contract leaves to 1.x (tenavu-contract#3).
- No release and no publication.

## Capabilities

### New Capabilities

none

### Modified Capabilities

- `data-policy`: company packs without detectors, exact envelope keys, floor names by last segment, conformance with the pack vectors.

## Impact

`com.tenavu.logger.policy` (loading and attribute masking), its tests, the copied contract files, `scripts/contract-files.sh`, README and architecture. Nothing is published, so no user is affected.

## Implicit requirements

- Errors and invalid input: a company pack with `detectors` fails the load naming the file's location (requirement "Company packs list names only").
- Limits: n/a: no new limit; the existing path and depth limits stand.
- Repetition and idempotency: n/a: masking and loading are unchanged in this respect.
- Concurrency: n/a: loading stays single-use and a loaded policy immutable.
- Security: this change tightens masking, except that company patterns no longer run: a value only such a pattern matched is no longer masked, and the load fails so that nobody relies on it silently.
- Logs and observability: n/a: no new log line; a key a floor detector changes is still neither returned nor logged.

## Open questions

none

## Documentation

`README.md`, `docs/architecture.md`, the heading cited by `docs/adr/0003`; after merge, the tenavu home in the brain vault.
