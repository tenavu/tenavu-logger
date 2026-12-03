## ADDED Requirements

### Requirement: Company packs list names only
A listed company pack with a `detectors` key, even an empty one, SHALL fail the load, naming the file's classpath location (contract §2 "Company packs"). A pack that no policy lists SHALL NOT fail the load for that reason.

#### Scenario: Company pack with a pattern
- **WHEN** a listed company pack has a detector
- **THEN** loading fails naming the file's location

#### Scenario: Empty detectors
- **WHEN** a listed company pack has `detectors: []`
- **THEN** loading fails naming the file's location

#### Scenario: Unlisted pack with a pattern
- **WHEN** the classpath has a company pack with a detector and no policy lists it
- **THEN** loading succeeds and its rules do not apply

### Requirement: Shipped pack patterns are bounded
The build SHALL fail when a shipped pack has a pattern with an unbounded repetition of a group or of a back reference, or one that turns on comments mode (contract §2 "Detectors").

#### Scenario: Unbounded repetition in a shipped pack
- **WHEN** the build's check reads the pattern `(x+x+)+y`
- **THEN** it reports it as unbounded

#### Scenario: Unbounded back reference
- **WHEN** the build's check reads the pattern `(a)\1+`
- **THEN** it reports it as unbounded

#### Scenario: Comments mode
- **WHEN** the build's check reads a pattern that turns on `(?x)`
- **THEN** it reports it

### Requirement: Floor names by the last segment
A top-level attribute whose key is a floor name whole or by its last dot-separated segment SHALL be removed and its key returned as a masked path (contract §2 "Values outside `content` and `payload`"). The exact envelope keys SHALL NOT be checked. A key a floor detector changes SHALL be removed without being returned, even when it also holds a floor name.

#### Scenario: Last segment
- **WHEN** attributes `service.token` and `http.request.header.authorization` hold opaque values
- **THEN** both are removed and both keys are returned

#### Scenario: Floor name elsewhere in the key
- **WHEN** attributes are named `app.token.type` and `app.tokenizer`
- **THEN** both pass

#### Scenario: Card number and floor name in one key
- **WHEN** a key holds a card number and ends in `.token`
- **THEN** the attribute is removed and no path is returned

## MODIFIED Requirements

### Requirement: Country packs
The module SHALL ship the `uk` pack identical to the contract's `packs/uk.yaml` and load named packs as contract §2 "Packs" and "Company packs" state, company packs from `tenavu/packs/<name>.yaml` on the classpath.

#### Scenario: Company pack
- **WHEN** `packs` names a company pack present on the classpath
- **THEN** its names apply

#### Scenario: Pack not turned on
- **WHEN** vector case `uk-nino-without-pack` runs
- **THEN** the value is unchanged

### Requirement: Company pack names
A pack name without `-` is reserved for packs that ship with tenavu (contract §2 "Shipped and company names"). A listed company pack without a `-` in its listed name or in its `name` SHALL fail the load, naming the pack.

#### Scenario: Company pack without a hyphen
- **WHEN** `packs` lists a company pack `acme`, or a listed `acme-uk` file has `name: acme`
- **THEN** loading fails naming the pack

#### Scenario: Unlisted pack without a hyphen
- **WHEN** the classpath has `tenavu/packs/acme.yaml` and no policy lists it
- **THEN** loading succeeds and its rules do not apply

### Requirement: Rules, actions and modes
The engine SHALL implement contract §2 "Classes", "Names", "Which rule wins", "`allow` entries", "Modes", "Strict mode", "`last4` and `hash` on a field" and "A name rule on an object or an array".

#### Scenario: Hash without a key warns once
- **WHEN** one loaded policy asks for `hash`, has no key and masks two values
- **THEN** both are redacted and one warning is logged

#### Scenario: Allow by path
- **WHEN** `allow` names one path and the same field name also appears elsewhere under a rule
- **THEN** only the value at that path is exempt

### Requirement: Envelope fields pass
`timestamp`, `severity_text`, `severity_number`, `trace_id`, `span_id`, `service.name`, `service.version`, `deployment.environment.name`, `tenavu.contract.version`, `tenavu.correlation_id`, `tenavu.masked_fields` and `tenavu.truncated` SHALL pass unchanged when their value is a single value ("Envelope keys and values"). They are exact keys: any other key SHALL be masked as an attribute.

#### Scenario: Envelope fields untouched
- **WHEN** each of those fields holds text that a detector matches
- **THEN** all pass unchanged and no path is returned

#### Scenario: Other service and severity keys
- **WHEN** `service.namespace` and `severity_detail.contact` hold an e-mail address
- **THEN** both are redacted and both keys are returned

### Requirement: Envelope keys and values
An attribute whose key a floor detector would change SHALL be removed, whatever its name. Under an envelope key, a single value is a string, a boolean, null or a number read exactly; any other value SHALL become `[REDACTED]`, except a list of strings in `tenavu.masked_fields`.

#### Scenario: Card number as an envelope key
- **WHEN** a key that starts like an envelope key (`service.`, `severity_`) but is not one of the exact keys holds a card number
- **THEN** the attribute is removed and its key is not returned as a path

#### Scenario: Object under an envelope key
- **WHEN** `service.name` holds a map with a `password`
- **THEN** its value is `[REDACTED]` and `service.name` is returned as a path

### Requirement: No allow-list or field rules outside content and payload
On those values `strict` mode, `allow`, `fields` rules and the names of a pack or policy SHALL NOT apply. The floor's names SHALL apply to an attribute's key ("Floor names by the last segment").

#### Scenario: Strict mode and body
- **WHEN** the mode is `strict` and `body` is text with an e-mail address
- **THEN** only the address is replaced and `body` is returned as a masked path

#### Scenario: Rules and allow ignored
- **WHEN** an attribute `postcode` is named by `uk` and a `fields` rule, and an allowed attribute holds an e-mail
- **THEN** `postcode` passes and the e-mail is replaced

#### Scenario: Floor name as a key
- **WHEN** a top-level attribute is named `client.secret`
- **THEN** it is removed and `client.secret` is returned as a masked path

### Requirement: Contract conformance in the build
The build SHALL run every masking and pack loading vector of a pinned `tenavu-contract` commit. A mismatch, or a vector file or case of those kinds that is not run, SHALL fail the build.

#### Scenario: All vectors pass
- **WHEN** the tests run
- **THEN** every case of every `vectors/masking/` and `vectors/packs/` file is executed and matches

#### Scenario: A case does not match
- **WHEN** an expected value differs from the output
- **THEN** the build fails naming the case id

## REMOVED Requirements

### Requirement: Pack patterns do not repeat a group without bound
**Reason**: company packs have no patterns, so no pattern from outside the module is ever loaded.
**Migration**: a company pack keeps only `names`; the shipped pack is checked by "Shipped pack patterns are bounded".
