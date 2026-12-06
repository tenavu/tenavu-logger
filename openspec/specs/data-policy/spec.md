# data-policy Specification

## Purpose
The connector's implementation of the data policy of the tenavu contract: loading its layers, masking values before they are logged, and proving conformance.

Section names in quotes are headings of `tenavu-contract` `docs/contract.md` §2 at the pinned commit. What the contract states as a default stays a default.

## Requirements

### Requirement: Floor
The engine SHALL implement contract §2 "Floor" and "Floor detectors on keys" for the values it masks.

#### Scenario: Floor cannot be lowered
- **WHEN** vector cases `floor-allow-does-not-exempt-floor`, `floor-cannot-be-lowered` and `floor-company-cannot-be-lowered` run
- **THEN** each output equals its expected value

### Requirement: Detectors and procedures
The engine SHALL implement contract §2 "Detectors", "Neutral detectors", "The `pan` procedure", "Order" and "Checksums".

#### Scenario: Match that fails its check
- **WHEN** vector cases `floor-pan-fails-luhn`, `default-iban-bad-checksum` and `uk-nhs-invalid-checksum` run
- **THEN** each output equals its expected value

#### Scenario: Pre-check changes nothing
- **WHEN** a value lacks a character a detector cannot match without
- **THEN** the output is the same as with that detector run

### Requirement: Rules, actions and modes
The engine SHALL implement contract §2 "Classes", "Names", "Which rule wins", "`allow` entries", "Modes", "Strict mode", "`last4` and `hash` on a field" and "A name rule on an object or an array".

#### Scenario: Hash without a key warns once
- **WHEN** one loaded policy asks for `hash`, has no key and masks two values
- **THEN** both are redacted and one warning is logged

#### Scenario: Allow by path
- **WHEN** `allow` names one path and the same field name also appears elsewhere under a rule
- **THEN** only the value at that path is exempt

### Requirement: Policy layers
The engine SHALL implement contract §2 "Layers" and "How layers combine". The application policy SHALL be read from `tenavu/policy.yaml` on the classpath. Without that file, the contract's defaults SHALL apply with the environment properties still applied over them.

#### Scenario: Application policy file
- **WHEN** `tenavu/policy.yaml` on the classpath sets `strict` mode
- **THEN** values are masked in strict mode

#### Scenario: No application policy
- **WHEN** there is no application policy and no property
- **THEN** the floor and `default` mode apply

#### Scenario: Property without a policy
- **WHEN** there is no application policy and `tenavu.policy.mode` is `strict`
- **THEN** values are masked in strict mode

#### Scenario: Diamond extends
- **WHEN** two company policies both extend a third
- **THEN** the third is applied once, at its first position

### Requirement: Country packs
The module SHALL ship the `uk` pack identical to the contract's `packs/uk.yaml` and load named packs as contract §2 "Packs" and "Company packs" state, company packs from `tenavu/packs/<name>.yaml` on the classpath.

#### Scenario: Company pack
- **WHEN** `packs` names a company pack present on the classpath
- **THEN** its names apply

#### Scenario: Pack not turned on
- **WHEN** vector case `uk-nino-without-pack` runs
- **THEN** the value is unchanged

### Requirement: Shipped packs cannot be replaced
A shipped pack SHALL be read from the module's own resources, never from `tenavu/packs/`. A classpath file `tenavu/packs/<name>.yaml` with a shipped pack's name SHALL fail the load, whether or not a policy lists it, and so SHALL a listed company pack whose `name` is a shipped pack's name. The error SHALL name the file's classpath location.

#### Scenario: Shipped pack from the module
- **WHEN** `packs` lists `uk` and the application's classpath has no `tenavu/` file for it
- **THEN** the shipped `uk` rules apply

#### Scenario: Shadowed uk pack
- **WHEN** the application or a dependency supplies `tenavu/packs/uk.yaml`, listed in `packs` or not
- **THEN** loading fails naming the file's location

#### Scenario: Company pack named as a shipped pack
- **WHEN** a listed `tenavu/packs/acme-uk.yaml` has `name: uk`
- **THEN** loading fails naming the file's location

#### Scenario: Company rules beside uk
- **WHEN** `packs` lists `uk` and a company pack with another name
- **THEN** the rules of both apply

### Requirement: Company pack names
A pack name without `-` is reserved for packs that ship with tenavu (contract §2 "Shipped and company names"). A listed company pack without a `-` in its listed name or in its `name` SHALL fail the load, naming the pack.

#### Scenario: Company pack without a hyphen
- **WHEN** `packs` lists a company pack `acme`, or a listed `acme-uk` file has `name: acme`
- **THEN** loading fails naming the pack

#### Scenario: Unlisted pack without a hyphen
- **WHEN** the classpath has `tenavu/packs/acme.yaml` and no policy lists it
- **THEN** loading succeeds and its rules do not apply

### Requirement: Unloadable policy
Loading SHALL fail, naming the file, for a policy or pack that is missing, unreadable, invalid against its contract schema, or in an `extends` cycle. No partial policy SHALL be returned, and a failed file SHALL NOT be skipped (contract §2 "When masking fails", "How layers combine").

#### Scenario: Missing company policy
- **WHEN** `extends` names a policy that is not on the classpath
- **THEN** loading fails naming it

#### Scenario: Invalid file
- **WHEN** a policy has an unknown key or a pack lacks `name`
- **THEN** loading fails naming the file

#### Scenario: Cycle
- **WHEN** two company policies extend each other
- **THEN** loading fails

### Requirement: Environment property values
A `tenavu.policy.mode` that is neither `default` nor `strict` SHALL fail the load, naming the property. An empty `tenavu.policy.hash_key` SHALL count as absent.

#### Scenario: Misspelt mode
- **WHEN** `tenavu.policy.mode` is `strictt`
- **THEN** loading fails naming the property

#### Scenario: Empty hash key
- **WHEN** the key is empty and a policy asks for `hash`
- **THEN** values are redacted and one warning is logged

### Requirement: Values outside content and payload
The engine SHALL apply the floor and the detectors in effect to `body`, `exception.message`, `exception.stacktrace`, `user.id` and every other top-level attribute, whoever fills it (contract §2 "Values outside `content` and `payload`").

#### Scenario: Secret in an attribute
- **WHEN** a top-level attribute value holds a Bearer token
- **THEN** the token is replaced and the attribute's key is returned as a masked path

#### Scenario: Stack trace
- **WHEN** `exception.stacktrace` holds a card number
- **THEN** it is reduced to its last four digits

#### Scenario: Detectors in effect
- **WHEN** a policy turns `email` off and `uk` on, and `body` holds an e-mail address and a NINO
- **THEN** the address stays and the NINO is replaced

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

### Requirement: User id
`user.id` SHALL be `[REDACTED]` whatever the mode and the `personal` action, never hashed or removed, and its path SHALL be returned.

#### Scenario: User id
- **WHEN** `user.id` is masked in `default` or `strict` mode
- **THEN** it is `[REDACTED]` and `user.id` is returned as a masked path

#### Scenario: User id under hash
- **WHEN** the `personal` action is `hash` with a key, or `remove`
- **THEN** `user.id` is still `[REDACTED]`

### Requirement: Array attributes and attribute keys
Each element of an array attribute SHALL be masked as a value; an array with a masked number SHALL become `"[REDACTED]"` whole; the path returned SHALL be the attribute's key. A top-level attribute whose key a floor detector would change SHALL be removed and its key SHALL NOT be returned.

#### Scenario: Array attribute
- **WHEN** one element of a string array holds an e-mail address
- **THEN** only that element changes and the key is returned once

#### Scenario: Number in an array
- **WHEN** a number array holds a card number
- **THEN** the whole attribute is `"[REDACTED]"`

#### Scenario: Card number as a key
- **WHEN** a top-level attribute's key is a card number
- **THEN** the attribute is removed and no path holds the number

### Requirement: Input forms
The engine SHALL accept a value as JSON text or as Java maps, lists, strings, numbers, booleans and nulls, and mask both by structure, reading numbers as contract §2 states.

#### Scenario: Same data, both forms
- **WHEN** one object with a nested `password` is given as JSON text and as maps
- **THEN** both outputs are equal and lack the password

#### Scenario: Number that cannot be read exactly
- **WHEN** a Java `double` holds more than 15 significant digits
- **THEN** it becomes `[REDACTED]` and its path is returned

### Requirement: Masked paths
The engine SHALL return, with the masked value, the paths it masked as contract §1 defines `tenavu.masked_fields`.

#### Scenario: More than 50 paths
- **WHEN** 60 fields are masked
- **THEN** all 60 values are masked and 50 paths are returned

### Requirement: Masking fails closed
The engine SHALL implement contract §2 "When masking fails" for values, keys and whole inputs, including an input it cannot read or a Java type it does not accept. It SHALL NOT throw the value back in an exception or a log message.

#### Scenario: Malformed JSON
- **WHEN** malformed JSON text holding a secret is masked
- **THEN** the result is `[REDACTED]` and no log message holds the secret

#### Scenario: Unsupported type
- **WHEN** a map holds an object of a type that is not accepted
- **THEN** that value becomes `[REDACTED]` and the rest is masked normally

#### Scenario: Unreadable attributes
- **WHEN** the map of top-level attributes is null or throws while it is read
- **THEN** the result is `[REDACTED]`, nothing is thrown and no log message holds a value

### Requirement: Caller data and concurrency
The engine SHALL mask synchronously in the calling thread and SHALL NOT change the objects it is given. One loaded policy SHALL be safe for concurrent calls.

#### Scenario: Complete on return
- **WHEN** a masking call returns
- **THEN** the result is fully masked and the work ran on the caller's thread

#### Scenario: Input after masking
- **WHEN** a map with a secret is masked
- **THEN** the caller's map is unchanged

#### Scenario: Concurrent calls
- **WHEN** different inputs are masked concurrently with one policy
- **THEN** each result holds only its own data and paths

### Requirement: Contract conformance in the build
The build SHALL run every masking and pack loading vector of a pinned `tenavu-contract` commit. A mismatch, or a vector file or case of those kinds that is not run, SHALL fail the build.

#### Scenario: All vectors pass
- **WHEN** the tests run
- **THEN** every case of every `vectors/masking/` and `vectors/packs/` file is executed and matches

#### Scenario: A case does not match
- **WHEN** an expected value differs from the output
- **THEN** the build fails naming the case id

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
A top-level attribute whose key is a floor name whole, or whose last dot-separated segments make one, SHALL be removed and its key returned as a masked path (contract §2 "Values outside `content` and `payload`"). The exact envelope keys SHALL NOT be checked. A key a floor detector changes SHALL be removed without being returned, even when it also holds a floor name.

#### Scenario: Last segment
- **WHEN** attributes `service.token` and `http.request.header.authorization` hold opaque values
- **THEN** both are removed and both keys are returned

#### Scenario: Several segments
- **WHEN** attributes `com.acme.api.key` and `app.client.secret` hold opaque values
- **THEN** both are removed and both keys are returned

#### Scenario: Floor name elsewhere in the key
- **WHEN** attributes are named `app.token.type`, `app.tokenizer` and `app.api.key.id`
- **THEN** all three pass

#### Scenario: Card number and floor name in one key
- **WHEN** a key holds a card number and ends in `.token`
- **THEN** the attribute is removed and no path is returned

### Requirement: Secret held as text
The engine SHALL implement the floor detector `secret_assignment` of contract §2 "Detectors" on every string it masks, in the same pass as the other secret detectors: the match is the floor name and its value, replaced as a whole, and overlapping spans merge (contract §2 "Order").

#### Scenario: Name and value in text
- **WHEN** vector cases `floor-assignment-equals`, `floor-assignment-colon` and `floor-assignment-json-in-string` run
- **THEN** each output equals its expected value

#### Scenario: Element and header line
- **WHEN** vector cases `floor-assignment-xml-element`, `floor-assignment-cookie-line` and `floor-assignment-authorization-line` run
- **THEN** each output equals its expected value

#### Scenario: Longer names and the placeholder
- **WHEN** a string holds `newPassword=abc`, `db_password=x` or `access_token=REDACTED`
- **THEN** it is left as it is

### Requirement: Spaced IBAN and phone forms
The `iban` detector SHALL also find groups of four characters one space apart, checked by mod 97 without the spaces, and `phone_e164` SHALL allow one space, dot or hyphen between digits (contract §2 "Detectors").

#### Scenario: Groups and separators
- **WHEN** vector cases `default-iban-in-groups`, `default-phone-with-separators` and `default-phone-not-a-timezone` run
- **THEN** each output equals its expected value

#### Scenario: Groups that fail the check
- **WHEN** vector case `default-iban-in-groups-bad-checksum` runs
- **THEN** the output equals its expected value

### Requirement: Single separators in a card number
The `pan` procedure SHALL join groups of digits separated by one space, hyphen, tab, U+00A0 or U+202F (contract §2 "The `pan` procedure").

#### Scenario: Tab and no-break spaces
- **WHEN** vector case `floor-pan-single-separators` runs
- **THEN** its output equals its expected value

#### Scenario: Two separators
- **WHEN** a number is split by two tabs
- **THEN** the groups stay apart and a group that fails Luhn alone is left
