# Design

1. **State of an execution.** The map of flow starts keeps its behaviour. The business keys have their own bounded, access-ordered map by Mule event id, looked up through the same ancestors, with the first-drop warning; the end of a flow moves the key to a second map of 1,000 ended executions, so that an `async` block still finds it and finished executions never push out live ones. Alternative rejected: one map with the starts, which would have to forget the key at the end.
2. **`businessKey` of type Object**, so that a number is accepted (a whole value is written without a decimal point) and an object is left out by the rule instead of failing the flow.
3. **Adoption** reads `getHeaders` (HTTP) and `getProperties().getUserProperties()` (JMS) through `ContextReader`, as the other fields of a start; no connector dependency. The start reads them even when its level is disabled, because later events need the key.
4. **Functions** with `@ExpressionFunctions`, using the core policy (floor and neutral detectors) with no application layer.
5. **Category** is computed after the outcome the event really carries (the application's wins), from the status `server.end` already reads.
