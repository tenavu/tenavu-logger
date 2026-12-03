# ADR 2: Masking is synchronous, with a pre-check

## Status

Accepted (2026-12-02).

## Context

Detectors cost CPU on every event. Running them on another executor or in an appender costs the
same CPU, adds a queue, loss and ordering to design, keeps unmasked values in memory, and a
returned result needs the masked value anyway.

## Decision

Mask in the calling thread. Skip a core detector only when a character it cannot match without is
absent, proven by a test per condition. Pack detectors always run.

## Consequences

- The result is complete when the call returns.
- CPU measured on an Apple M5, Java 17, one thread, JSON text with a company policy, the `uk`
  pack, rules by name and path, and `hash`: about 7 µs for 200 bytes, 76 µs for 2 KB, 270 µs for
  7 KB. No threshold is specified.
