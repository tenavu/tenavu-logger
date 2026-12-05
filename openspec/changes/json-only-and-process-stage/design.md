# Design

## Context

Bruno decided on 2026-12-04, after the CloudHub 2.0 run, that tenavu events are JSON only, and on 2026-12-05 that the process stage is lowercase snake_case normalised by the connector. The contract changed first (tenavu-contract#15).

## Decisions

- **Normalise in `LogEvent.accept`, after masking.** The stage already passes through the one masking pass of the top-level values; normalising where the masked value is accepted keeps one place for it, serves `log`, `log-to-target` and `log-request` alike, and matches the contract's "after the data policy". Normalising before masking would hide an e-mail address from the detectors (`a@b.com` becomes `a_b_com`).
- **A leftover `tenavu.log.format` is ignored, without a warning.** Nothing is published, and Mule properties are free-form; a warning would be code kept for a property that never shipped.
- **"Own list" keeps an application of its own.** It needs an application-wide `tenavu.log.headers` of exactly `X-Request-Id`; `src/it/debug-bodies` asserts the default `content-type` header, so the application `src/it/text-rendering` becomes `src/it/header-list`, holding that one test and the leftover `tenavu.log.format=text`.
- **"Event size" is removed and added again as "Event size on the JSON"**: a MODIFIED requirement cannot drop its scenario "Same drops in text" (`openspec validate` refuses it).
- **ADR 8 supersedes ADR 7**, which stays for the record.

No other decision between real alternatives.
