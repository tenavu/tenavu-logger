## Why

The contract closed the masking floor gaps of `tenavu/tenavu-contract#3` and two found in review (`tenavu-contract` PR 23, SW-340): a secret held as text, floor names over several segments of an attribute key, spaced IBAN and phone forms, more single separators in a PAN, a composite error that holds a database error or a SOAP fault, and a received business key folded into one line. The engine must follow it before 1.0.0.

"Contract" means `tenavu/tenavu-contract` `docs/contract.md` at the commit pinned in `src/test/resources/contract/commit`.

## What Changes

- A new floor detector `secret_assignment` (`name=value`, `name: value`, `<name>value</name>`, header lines), run on every string like the other secret detectors.
- A top-level attribute is removed when a run of its last dot-separated segments is a floor name (`com.acme.api.key`), not only its last segment.
- The `iban` detector also finds groups of four with one space; `phone_e164` allows one space, dot or hyphen between digits.
- The `pan` procedure joins digit groups with a single tab, U+00A0 or U+202F as well as a space or hyphen.
- The `error` trace point leaves out `exception.message` and `exception.stacktrace` when a child error, at any depth, is a DB error or a SOAP fault, not only the top error.
- A received business key (header or user property) that holds a comma is not adopted.
- The pin moves to the contract commit that holds all of this; the new vectors run in the build.

## Out of scope

- Object keys in strict mode, a PAN glued to other digits, an NHS number on a timestamp and a number held as a double stay documented limits of the contract.
- Overriding `ANY` or a status row of the error table (belongs to `tenavu-errors`).
- README and the "Not verified" list (another session owns them); no release and no publication.

## Capabilities

### New Capabilities

none

### Modified Capabilities

- `data-policy`: the floor detector for text, attribute keys over several segments, IBAN, phone and PAN forms.
- `business-trail`: a received key with a comma.
- `trace-point-context`: composite errors.

## Impact

`com.tenavu.logger.policy` (detectors, PAN scanner, checksum, attribute masking), `BusinessKey`, `TracePointFields`, their tests, the copied contract files. Nothing is published.

## Implicit requirements

- Errors and invalid input: a value of a detector's pattern that fails masking becomes `[REDACTED]` as for every detector (contract §2 "When masking fails"); a child error that cannot be read keeps the data out.
- Limits: the value of `secret_assignment` is bounded by its pattern; child errors are followed to a depth of 32, and deeper ones are treated as holding data.
- Repetition and idempotency: n/a: masking is applied once, as before.
- Concurrency: n/a: detectors are immutable and shared as before.
- Security: this change tightens masking and the exception message; the text `REDACTED` right after a name is not matched again, so `url.query` keeps its parameter names.
- Logs and observability: the warning about an unusable received key now also names the comma.

## Open questions

none

## Documentation

`README.md` states the floor and its limits; another session owns it now, so the change leaves it to a follow-up: a card with the owner `brunosouzas`. After merge, the tenavu home in the brain vault.
