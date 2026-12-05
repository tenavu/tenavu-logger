# Design

## Context

The SW-335 spike (2026-12-05, CE 4.9.0, `mule-core` already `provided`) measured three ways to know that the attributes after a call are the call's own, and the cost of each read. Bruno chose the declared type (SW-337); the contract changed first (tenavu-contract#16).

## Decisions

- **The declared attributes type, from the extension model, once per scope.** `MuleContext.getExtensionManager().getExtensions()` gives the `ExtensionModel` whose XML prefix is the wrapped operation's namespace; its `OperationModel` of that name (at the extension level or under a configuration) gives `getOutputAttributes().getType()`. A `VoidType` gives the rule "never"; a type with the `ClassInformationAnnotation` gives "class" with its class name; any other type gives "identity". The lookup runs with `Wrapped.find`, at the first execution, and its rule is cached in `CallFields.Target`: 8 to 238 µs once, then about 5 ns per call. Rejected: `MetadataService` (no injection by type, 10.1 s and a failure in MUnit for `getOperationMetadata`); identity alone for every connector (an HTTP call after an HTTP call has a new object of the same class, which is right, but a scope cannot tell that `file:write` declared nothing).
- **"Class" matches by name.** The connector's classes live in its own class loader, so the check walks `getClass()` and its superclasses comparing `getName()` (`LocalFileAttributes` extends `FileAttributes`), cached per class.
- **A failed lookup falls back to today's behaviour.** Without a model (no extension manager, a model that throws, an operation it does not list), only `http`'s attributes are read, as before this change.
- **The error is read through public types, then by reflection.** The cause chain is walked once, at most 64 deep: the first `ErrorMessageAwareException` (mule-api) gives the failed HTTP response's attributes; the first `java.sql.SQLException` its SQLSTATE and vendor code; the first cause whose class is named `org.mule.soap.api.exception.SoapFaultException` its `getFaultCode()` and `getSubCode()` through `ContextReader`, since that class is in the WSC's class loader.
- **Getters through `ContextReader`.** The reads by name (`getStatusCode`, `getAdditionalTransportData`, `getAffectedRows`, the JMS headers, `getSize`) use the existing reader, which caches the `Method` per class and warns once on a failure.
- **`messageAttributes` on `log-request`.** The scope cannot see the message before its chain runs; the parameter, evaluated before the call like `payload`, is the only public way. It is read only when the rule is "identity".

Open, for G1: a scope with several operations (proposal, question 1) and the parameter (question 2).
