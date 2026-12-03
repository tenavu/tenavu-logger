# ADR 3: A shipped pack cannot be replaced

## Status

Accepted (2026-12-02). The rule is in the contract, section 2 "Shipped and company names".

## Context

A classpath file with the name of a shipped pack could win (and drop the `uk` names and
detectors) or be ignored (and lose the company's rules). Both fail silently.

## Decision

Such a file stops the load, listed or not. The shipped file lives at
`com/tenavu/logger/packs/uk.yaml`, read through the engine's own class; the jar ships nothing under
`tenavu/packs/`. A company adds rules in a pack with another name, which needs a `-`.

## Consequences

- An application that carries `tenavu/packs/uk.yaml` does not deploy; the error names the file.
- Names without `-` stay free for packs tenavu ships later.
