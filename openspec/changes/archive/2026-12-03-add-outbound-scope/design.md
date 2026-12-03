# Design

## Context

Measured in a throwaway copy of the extension with a scope on 2026-12-03 (Mule CE 4.9.0, MUnit embedded, Java 17):

- After success, the payload, its media type, attributes and variables set inside the scope are visible; a null payload stays null.
- A `Chain` error arrives as an internal `MessagingException` that implements the public `MuleException`; `getExceptionInfo().getErrorType()` gives namespace and identifier. This held for `raise-error`, a connector error, an expression error and two nested scopes.
- Passing that throwable to `CompletionCallback.error` keeps the error type, the description, the failing component and the variables: the flow's `on-error-continue` by type matches.
- A scope with `CompletionCallback<Object, Object>` gets `target` from Mule. With it the message is left as it was, the variable holds the chain's result and variables set inside are lost.
- The parameters are evaluated once, before the chain.
- A scope accepts no parameter that can be written as a child element: the `Map` needs `@ParameterDsl(allowInlineDefinition = false)`.

From the spike of 2026-12-02: `InitialisationException` from the operations class fails the deployment of an application that uses only a scope.

## Goals / Non-Goals

**Goals:** the scope on the existing event builder.
**Non-Goals:** see proposal.md "Out of scope".

## Decisions

### A method of `LogOperations`

The scope needs the same properties, policy, warnings and loggers as the operations, and no configuration (a scope cannot receive one). Rejected: a class of its own, which would repeat `initialise()`.

### The `target` stays

Mule adds it to a scope that passes a result through. It is kept and specified. Not tried: a `Void` callback to remove it, because the scope must hand the call's result to the flow.

### The call logic in its own class

`OutboundCall` (plain Java over `Chain` and `CompletionCallback`) times the chain, takes the error type and writes through a function the operations give it. JUnit drives it with fakes for what a Mule test cannot set up: two overlapping executions with different correlation ids, an error without a Mule type, an attribute that throws. Rejected: the logic inside the annotated method, testable only in a runtime.

### Error type from `MuleException`

`error instanceof MuleException` then `getExceptionInfo().getErrorType()`, public in `mule-api`. Anything else leaves `error.type` out. Rejected: the internal `MessagingException`, and reading `getEvent()` by reflection.

### The scope's fields go into the event builder

`LogEvent.Fields` gets the duration and the scope's error type, so they are masked, validated, ordered and sized with the rest, and a caller's entry with the same key is left out. `Fields` also says that the event is the scope's, so a caller's `error.type` and `tenavu.duration_ms` are left out whether or not the scope has a value of its own, on both events and on success. `tenavu.duration_ms` is never dropped by the size limit.

### Time

`System.nanoTime()` held in the execution's own closure: nothing shared between executions. The clock starts after `BEFORE_REQUEST` is written, so the logging of the first event is not counted.

### Parameters once

The values the SDK evaluated are kept for both events; an `attributes` map is copied then, so a later change by the call does not show. `OutboundCall` makes that copy and guards it as the event is guarded: a map that cannot be read gives the existing `attributes`/`unreadable` warning, events without the attributes, and the chain still runs.

## Risks / Trade-offs

- An error handled further out is still logged at `ERROR` here (open question 3).
- The duration covers everything inside the scope, not only the connector call: the README says to keep only the call inside.
- Both events mask `attributes`, so a large map costs twice.
- The runtime's error class is internal; the public interface it implements is what is used, and MUnit covers it on each runtime tested.
