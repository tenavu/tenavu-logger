# Design

## Context

Today the extension has no configuration (the Javadoc of `TenavuLoggerExtension` says why), and `AutomaticRegistration` is built by the runtime from `registry-bootstrap.properties` whether or not the application has an element of the extension (ADR 10). Settings are read as properties by `Shared` and `Automatic`.

## Decisions

1. **Value providers, not Java enums.** An SDK enum writes its constant name in the XML (`SERVER_START`), which would change the public value `server.start`. A value provider (`@OfValues`) gives Studio the list and leaves the parameter a string, so no XML value changes and the contract's values stay as they are. Alternative rejected: enums, because they change names that cannot be removed after publication.
2. **One element, properties as the source of the defaults.** The element's fields default to `${tenavu.*}` properties, so an application with properties and no element works as today, and one with the element and the placeholders in the example reads the same properties. Alternative rejected: an element that replaces the properties, because the automatic events and CloudHub's property-per-environment practice need them.
3. **The element is recommended until the spike says otherwise.** A required element would force a `config-ref` on every operation, and the automatic events may not see it. If the spike shows they can read an element found by type, `environmentName` becomes required there; if not, the element is documented as the place to see the settings and the property stays what the events read.
4. **`hashKey` stays out of the element.**
5. **The rename is a plain rename.** `log-json` replaces `log-to-target` in the schema; the old name is not kept, because 1.0.0 is not published.

## Risks

- The element and the properties disagree (a literal in the element, another value in the property): the automatic events would use the property. The load fails the deployment when both are set to different values.
- Studio's behaviour with providers is not documented for operations without a connection: the spike checks it before the tasks that depend on it.
