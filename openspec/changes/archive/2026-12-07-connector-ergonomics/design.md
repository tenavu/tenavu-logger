# Design

## Context

Today the extension has no configuration (the Javadoc of `TenavuLoggerExtension` says why), and `AutomaticRegistration` is built by the runtime from `registry-bootstrap.properties` whether or not the application has an element of the extension (ADR 10). Settings are read as properties by `Shared` and `Automatic`.

## Decisions

1. **Value providers, not Java enums.** An SDK enum writes its constant name in the XML (`SERVER_START`), which would change the public value `server.start`. A value provider (`@OfValues`) gives Studio the list and leaves the parameter a string, so no XML value changes and the contract's values stay as they are. Alternative rejected: enums, because they change names that cannot be removed after publication.
2. **One element, properties as the source of the defaults.** A field the element leaves out takes the `tenavu.*` property of the same meaning (in code, not as a `${}` default, which would fail a deployment without the property), so an application with properties and no element works as today, and one with the element and the placeholders in the example reads the same properties. Alternative rejected: an element that replaces the properties, because the automatic events and CloudHub's property-per-environment practice need them.
3. **The element is recommended until the spike says otherwise.** A required element would force a `config-ref` on every operation, and the automatic events may not see it. If the spike shows they can read an element found by type, `environmentName` becomes required there; if not, the element is documented as the place to see the settings and the property stays what the events read.
4. **`hashKey` stays out of the element.**
5. **The rename is a plain rename.** `log-json` replaces `log-to-target` in the schema; the old name is not kept, because 1.0.0 is not published.

## Spike result (task 1.2)

Run with a throwaway `src/it` application whose only link to the element was the XML (kept as a patch in the session notes, not in this change):

- The automatic events **can** read the element with no operation referring to it: the extension manager gives its configuration (`getConfigurationProvider(<name>)`), and `environmentName="${...}"` arrives already resolved.
- It is **not available at `initialise`**: the provider is absent then and present at the first event. The component locator lists the element at `initialise` but gives neither its component nor its parameters.
- So the deployment check for the environment cannot read the element. At `initialise` the locator tells whether an element exists; if it does, the check moves to the first event, which falls back to the property and, with neither, fails the flow's events with a warning once (never the application's own flow).

Decision 3 becomes: the element is **recommended**, not required: an application with neither the element nor the property still fails at deployment, and one with the element and no property fails at its first event, not at deployment. Studio's display (task 1.1) is the owner's check with the installed connector.

## Risks

- The element and the properties disagree (a literal in the element, another value in the property): nothing is written and one warning names the field, at the first use; the element is read after the deployment, so the check cannot fail it.
- Studio's behaviour with providers is not documented for operations without a connection: the spike checks it before the tasks that depend on it.

## Built as

- The value providers are open (`isOpen`): the editor lists the values and takes another text or an expression.
- The help text is `@Summary` and `@Example`: the build writes the Javadoc of the parameters into `target/generated-sources/annotations/tenavu-logger-extension-descriptions.xml` empty, so a Javadoc `@param` shows nothing in the editor.
- The operations do not take `@Config`: they, the scope and the automatic events read the element the same way, from the extension manager at the first use, so one object for each application holds the final values (`Shared.Loaded`) and each problem is said once.
- The fields of the element take no expression, so its configuration is static. An element that cannot be read is warned about and read again at the next use. Two elements fail the deployment.
