# Design

- `secret_assignment` is three patterns of one detector, taken from the contract's table. A value that is exactly `REDACTED` is not matched (a negative look-ahead of the contract's pattern), so the `url.query` rule that writes `name=REDACTED` is not applied twice.
- The IBAN check removes the spaces of a match before mod 97; the compact pattern is unchanged.
- Child errors are followed recursively to a depth of 32 (`Error.getChildErrors()`); past that, any child counts as holding data, so the data stays out.
