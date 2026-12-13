## Why

The contract (SW-325, pin `0d22119`) lets a cause of a problem carry `referenceId` and `upstreamCode`, which `tenavu-errors` writes for a composite response. `Problem.CAUSE_MEMBERS` does not know them, so a problem with such a cause loses `tenavu.problem.causes` whole, with a warning that says the schema rejects it, although the schema takes both (SW-380; SW-374 was its duplicate).

## What Changes

- A cause of `problem.causes` takes `referenceId` (a non-empty string) and `upstreamCode` (1 to 80 ASCII letters, digits or `_`), as the pinned schema says.
- `referenceId` is masked as any string of a cause. An `upstreamCode` that the floor or any detector in effect would change is left out of its cause, never masked; the cause stays.
- The conformance vectors of the contract's composite response (`vectors/errors/composite-response.json`) are copied at the pin and run: every cause they expect is logged with its members.
- The matching line of `docs/limits.md` ("Not verified") goes.

## Capabilities

### Modified Capabilities

- `trace-point-context`: "Problem fields" lists the two members and the rule for `upstreamCode`.

## Out of scope

- Reading a composite response or building the problem: that is `tenavu-errors`.
- Other members of a cause, and the error table vectors (`vectors/errors/default-table.json`, `override-and-passup.json`), which are not run here.
- Recording a path in `tenavu.masked_fields` for an `upstreamCode` that is left out: nothing is masked (contract section 2, "Values outside `content` and `payload`").

## Depends on

`tenavu-contract` at `0d22119` (already the pin): section 2 for the masking, section 3, "Composite responses", for the members.

## Open questions

None.

## Implicit requirements

1. Errors and invalid input: a cause whose `referenceId` is empty or not text, or whose `upstreamCode` is not text or does not match the pattern, is rejected by the schema, so `causes` is left out whole with a warning that holds no value, as for any other member.
2. Limits: unchanged (at most 20 causes, the size order of section 1).
3. Repetition and idempotency: n/a, a pure function of the problem.
4. Concurrency: n/a, no shared state.
5. Security: `referenceId` goes through the floor and the detectors like the other strings of a cause; an `upstreamCode` a detector would change is dropped instead of masked, so a mask never stands in for a code. A masking failure on it drops the member, never passes it.
6. Logs and observability: no new warning for a dropped `upstreamCode` (it is a rule, not a fault); the existing warning for a rejected cause stays.

## Documentation

`README.md` (the problem fields paragraph), `docs/limits.md` (removes the "Not verified" line), `scripts/contract-files.sh` and `src/test/resources/contract` (one more vector file copied).
