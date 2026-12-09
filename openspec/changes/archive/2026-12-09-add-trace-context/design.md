## Decision

The three operations take `org.mule.sdk.api.runtime.source.DistributedTraceContextManager` as a parameter, which the runtime injects and the XML schema does not show (`SchemaIT` passed with it in the spike). `getRemoteTraceContextMap().get("traceparent")` is parsed in one place and given to the event as it is built.

Rejected: the runtime's internal tracing classes (internal API, and could reach the automatic events) and `Mule::lookup` or a DataWeave function (no supported source there either).

Not shown by the spike: why a traced execution can read flag `00` with `sampler` `always_on` (seen for most executions started by an MUnit test). It does not change what is written.
