# ADR 9: The attributes after a call are read as the operation's declared type allows, from the runtime's extension model

## Status

Accepted (2026-12-05), with the change `per-connector-call-fields` (SW-337).

## Context

`log-request` reads the call's result to fill the fields per connector of the contract (section 1,
"Fields per connector", [tenavu-contract#16](https://github.com/tenavu/tenavu-contract/pull/16)).
What the message holds after a call is not always the call's: on CE 4.9.0 `file:write`,
`sftp:write` and `jms:publish` leave the previous call's attributes on the message, and every `db`
operation sets them to null (the SW-335 spike, brain vault
`10-personal/projects/mulesoft/tenavu/evidence/spike-campos-por-conector-2026-12-05.md`). A status
read from an earlier HTTP call's attributes would be a wrong field, written as if the call had
answered it. Until this change the scope read the attributes for `http` only.

The SDK gives an operation no public way to know what the operation it wraps declares. The
extension model does: each `OperationModel` has `getOutputAttributes().getType()`, a `VoidType`
when the operation declares no attributes, and a type with a `ClassInformationAnnotation` naming
the class when it declares one (`jms:consume` declares `java.lang.Object`, a custom static type).
The models are reached through `MuleContext.getExtensionManager()`, which is `mule-core` only and
deprecated, as the class loader of [ADR 1](0001-policy-on-the-classpath.md) is.

## Decision

- At a scope's first execution `Targets` finds the operation it wraps (`Wrapped`), then reads its
  declared output attributes type once, by the extension's XML prefix and the operation's name (the
  element's or its camel case, `bulk-insert` is `bulkInsert`), at the extension's level or under a
  configuration. `AttributesRule` turns it into a rule, kept with the target. Whatever the rule,
  attributes that are the same object as `messageAttributes` are not read:
  - `NEVER` for a void type: the attributes after the call are not read;
  - `CLASS` for a class other than `Object`: read only when they are another object than
    `messageAttributes` and their class, a superclass or an interface has that name, compared by name because the class lives in the connector's class loader, the names of a
    class kept in a `ClassValue`;
  - `IDENTITY` for `Object` or no class: read only when they are another object than the
    `messageAttributes` parameter (default `#[attributes]`), evaluated before the call; a null
    `messageAttributes` proves nothing, so they are not read;
  - `HTTP_ONLY` when the model cannot be read (no extension manager, a model that throws, an
    operation it does not list): `http`'s attributes are read, as before this change, when they
    are another object than `messageAttributes`.
- A DB count is read from the result only when it is another object than the scope's `payload`.
- Nothing else is read through internal API: the error is read through public types
  (`ErrorMessageAwareException`, `java.sql.SQLException`) and the class named
  `org.mule.soap.api.exception.SoapFaultException`, by getter name.

Rejected: the public `MetadataService` (it is not injected by type, and `getOperationMetadata` took
10.1 s and failed in MUnit); identity alone for every connector (it cannot tell that `file:write`
declared nothing: the attributes it leaves are another object than before only by chance of the
flow); a list of operations per connector in this extension (it would go stale with each connector
release, silently).

## Consequences

- Each new runtime version needs the lookup checked: the MUnit suites of the change fail when it
  stops working ("Read after a call" reads `file.size` only through the model), and a failure falls
  back to `http` only, never to a stale field.
- The lookup costs 8 to 238 us once per scope; each call then pays an identity or class check of a
  few nanoseconds ([performance](../performance.md)).
- A connector that changes its declared type changes what is read, with no change here; one that
  declares a class but hands back another (none seen) loses its fields.
- Attributes that are the same object as `messageAttributes` are never read, whatever the rule: an
  operation with a `target` leaves the message's attributes as they were. For the same reason a DB
  result is read only when it is another object than the scope's `payload`.
- `jms:consume` depends on `messageAttributes`: an application that sets it to `#[null]`, or a
  message with no attributes before the call (as an MUnit test starts), gets no field read from
  the consumed message's attributes.

## Links

[The spec](../../openspec/specs/outbound-request-logging/spec.md), the
[contract](https://github.com/tenavu/tenavu-contract/blob/1135f79/docs/contract.md) and
[ADR 5](0005-scope-around-outbound-calls.md).
