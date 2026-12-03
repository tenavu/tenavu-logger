## Decision: the detector reader stays in the runtime

With company detectors rejected, the only patterns loaded are the shipped pack's. The loader rejects the `detectors` key in any other pack before reading it, and reads the shipped pack's detectors as before, with the same checks (shape, regex, repetitions, checksum).

- Chosen: keep the reader unchanged. Removing its checks would rest on no foreign file ever answering for the module's own resource, which ADR 1 does not measure for a `sharedLibraries` jar; and "Unloadable policy" keeps holding for every pack.
- Rejected: remove the checks, or move `Repetitions` to the tests. It saves little code and leaves no guard at deployment.
- Accepted cost: no application can reach the reader's error branches, so their tests go. The repetition check keeps its tests by being called directly, and `ShippedPackTest` runs it over the shipped pack, so a bad shipped pattern fails the build before any deployment. `luhn` and `mod97` in a pack detector have no test, as `uk` uses only `mod11`.

The loader and the schema still reject the same files an application can supply, except the hyphen rule, which is the loader's alone. `PolicyLoadingTest` gives a company pack with detectors to both.

Nothing else is a decision: the exact keys replace the two prefixes, and the last segment is checked after the floor detectors have run on the whole key.
