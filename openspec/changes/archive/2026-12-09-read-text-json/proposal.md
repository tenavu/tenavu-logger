## Why

A JSON document that Mule types `text/json` is not read as JSON: `content` and `payload` become `[REDACTED]`, the upstream body of an error is masked as plain text, and a business key from it is not written. The File connector 1.5.3 gives a `.json` file that type, so a flow that reads a JSON file loses the field until its author sets `outputMimeType` (SW-372, Limits review; `docs/limits.md`, "The media type decides").

## What Changes

- `text/json` is read as JSON, masked by structure, wherever `application/json` and `+json` are: `content`, `payload`, the upstream body of an error and a business key.
- No new element, attribute or property.

## Capabilities

### Modified Capabilities

- `log-operation`: "Content forms" lists `text/json` among the JSON types.

## Out of scope

- Other legacy JSON types (`application/x-json`, `text/x-json`) and any guessing of the type from the content.
- `text/xml`, `application/xml` and CSV for `content` and `payload` stay `[REDACTED]`.

## Depends on

Nothing in `tenavu-contract`: it does not name the media types read as JSON; the types are this connector's rule.

## Open questions

None. Bruno chose to fix it (2026-12-09).

## Implicit requirements

1. Errors and invalid input: a `text/json` body that is not valid JSON is handled as `application/json` is (malformed JSON, data-policy), never failing the flow.
2. Limits: the 1 MiB limit of "Large input" applies as for `application/json`.
3. Repetition and idempotency: n/a.
4. Concurrency: n/a, the same read of the same source.
5. Security: a body now read by structure was `[REDACTED]` whole before; masking by key is the protection, as it already is for `application/json`. A secret under a key the policy does not know is no longer hidden by the type. Documented in `docs/limits.md`.
6. Logs and observability: n/a.

## Documentation

`README.md` (the media type table), `docs/limits.md` (removes the `text/json` line).
