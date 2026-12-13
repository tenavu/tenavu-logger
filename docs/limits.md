# Limits

What the connector does not do, what its limits are and what no test has shown.
[tenavu.com](https://tenavu.com/docs/logger/) says how to use it; this page is for the person who must know where it stops.

## Limits of the operations

- A JSON or text `content` or `payload` over 1 MiB is not parsed and becomes `[REDACTED]`. Java
  values are not bounded: a large one is masked whole on the flow's thread.
- An event is at most 7168 bytes, measured on its JSON; above that
  `tenavu.payload`, `tenavu.content`, `exception.stacktrace`, `tenavu.upstream.body` and
  `tenavu.problem.causes` are dropped, in that order, and
  `tenavu.truncated` is `true` (contract section 1, "Size"); then the parts of
  [`tenavu.summary`](https://tenavu.com/docs/logger/the-event/#the-summary) go. At `DEBUG` a real stack trace often
  passes the limit by itself, and then the `error` event is written without
  `exception.stacktrace` and with `tenavu.truncated`: this is the rule working, not a lost event. The
  rest of the event (`error.type`, `exception.message`, the location) is still there.
- A stream that is not repeatable is not read, so that the next processor still can: it becomes
  `[REDACTED]`. Use a repeatable streaming strategy for what you want logged.
- `tenavu.upstream.body` is read only from a repeatable stream or a value in memory: with
  `non-repeatable-stream` on the request there is none. Over 1 MiB there is none either.
- The `problem` is not checked against the response the flow sends, and the connector does not
  write once for each failure: both are the caller's.
- In an error handler declared outside any flow, `tenavu.flow.name` comes from the `error` parameter
  of `log` and `log-json`: a failure raised by a processor of the handler itself, or an `error` the
  application replaces by something else, leaves no name. It is the flow of the failing processor,
  so a failure in a private flow shows the private flow, also on an end a shared handler writes.
- The scope `log-request` in such a handler is handed the error by the connector's processor
  interceptor ([ADR 11](adr/0011-error-of-a-scope-in-a-shared-handler.md)): on a runtime that does
  not intercept it, its events have no flow name, with a warning.
- Business keys are kept in memory, for at most 10,000 executions with no end (past that the least
  recently used one is dropped, with one warning, and its later events have no key) and, apart from
  them, the last 1,000 ended ones. An `async` block that logs after more than 1,000 other executions
  ended finds none. An execution that logs no `server.end` or `consumer.end` stays among the first.
- The starts of flows are kept in memory too, at most 10,000 at once. Past that the eldest is dropped, with one
  warning, and its end has no duration and no summary.
- A second [execution summary](https://tenavu.com/docs/logger/the-event/#the-summary), of part of an execution, is possible only from a
  start made when none of that execution's starts is held any more and 1,000 other executions had
  their summary or lost it since.
- The business key does not cross applications by itself: see [sending it on](https://tenavu.com/docs/logger/follow-a-record/#send-it-to-the-next-application).
- The media type decides, so check what a source declares. JSON is `application/json`,
  `text/json` (the type the File connector 1.5.3 gives a `.json` file) and `*+json`; a source
  that declares any other type for JSON, such as `application/x-json`, is `[REDACTED]` as a
  `content` or `payload`. A `text/json` `content` or `payload` is masked by key like any JSON, so
  a secret under a key the policy does not know is written; before, the type hid the whole value.
- `content` and `payload` take expressions. A literal (`content="note"`) is read by Mule as the
  name of a global element, and the operation fails: write `content="#['note']"`.
- A `loggerCategory` that holds `#[` further on (`orders.#[...]`) is not an expression to Mule: the application
  deploys, and the value is ignored, with a warning. One that is an expression stops the deployment.
- Mule hands the numbers of `attributes` over as `double`, so a long decimal can arrive already
  rounded. Pass exact numbers as strings.
- `tenavu.correlation_id` is not masked (the contract), and Mule can take it from a caller's
  header: do not accept personal data there.
- `trace_id` and `span_id` are written by `log`, `log-json` and `log-request` only when the
  runtime gives them a W3C `traceparent`: measured on Mule CE 4.11.7 with the exporter on
  (`mule.openTelemetry.tracer.exporter.enabled=true`, `.type=HTTP`, an `.endpoint` and
  `.sampler=always_on`); whether `enabled=true` alone is enough was not tried. With the export off, and on 4.9.0, it gives
  none and the events have neither. The automatic events never have them. A trace the sampler
  drops still gives ids, which no tracing tool will show. A caller that sends a `traceparent`
  chooses the `trace_id`: do not trust it as proof of origin. Not verified: the ids on Mule 4.10,
  4.12 and 4.13, on CloudHub 2.0 or on an EE runtime.
- Once the parameters are evaluated, logging does not fail the flow. An expression that fails or
  cannot be coerced is a Mule error of the flow, as anywhere.
- The operations run on Mule's default thread type for them (CPU light), reading included: an
  input close to 1 MiB takes tens of milliseconds of that thread (estimated from ADR 2).
- The platform or the application's `log4j2.xml` may add text around the line.
- The first request after a start takes longer than the next ones. At the deployment the connector builds
  one made-up execution, with the core policy and state of its own, and writes none of it: its classes are then
  loaded. What Mule does for the first use of an operation is left to the first request
  ([performance](performance.md#the-first-request-with-the-first-event-prepared-at-the-deployment)). If
  this step fails, one warning is written and the application deploys.
- On CloudHub 2.0, `additivity="false"` on `tenavu.logger` with a console appender of its own lost every event, and
  nothing reported an error (Mule 4.9.17 LTS, 2026-12-04, before the categories). Without both, the events went to
  the root logger and all of them arrived. No other appender was tried with that setting.

## Limits of the automatic events

- The registration (a `registry-bootstrap.properties` in the extension's jar) is not documented by
  MuleSoft: a runtime upgrade may stop loading it with no error. The sign is the missing deployment
  line ([ADR 10](adr/0010-automatic-events.md)).
- A held start is lost if the process dies before it is written, and a hung execution shows none
  until then. A held start keeps the time of the beginning, so the order of the lines is not the
  order of time. Holding applies only to flows with an APIkit router or that can reach a
  hand-written start (an expression as `tracePoint`, a dynamic `flow-ref` and a configuration that
  cannot be read count as able to; so does a start logged in the application's default error
  handler, for every flow).
- An end logged in an `async` block after the flow ended duplicates the automatic one.
- An `on-error-continue` that sets no `vars.httpStatus` reads as `success`.
- When an error leaves a flow, `vars.tenavuErrorStatus` wins over `vars.httpStatus`, also one left
  by an earlier failure that an `on-error-continue` swallowed. An application whose own handler and
  listener then answer another status gets the older one on `server.end`.
- A failure of the listener's response expression and a client that disconnects are not seen. On a
  failed flow that started `async` work, the duration includes it.
- An application that disables `PIPELINE-MESSAGE` notifications gets no flow events, with no warning.
- A call with a `target`: the event has the fields known before the call and, for `http` only, the
  response status; the fields that come from the result (response size, affected rows, a consumed
  message's identifiers) are left out. The status comes from the HTTP connector's own notification
  (verified with 1.11.3): where it is not sent, the status is left out.
  When the operation completes before that notification (a loaded runtime), `client.end` waits: it
  is written when the status arrives, with the time of that moment and so possibly after later events
  of the flow (even after its `server.end`), or, after one second without a notification, without
  the status. `tenavu.duration_ms` is the call's, measured when it completed. The `tenavu.summary`
  entry of such a call is recorded at completion and has no status (a decided limitation, SW-362).
- A size and media type of what is sent are written only for the operations that send something
  (`http:request`, `wsc:consume`, `jms`, `vm` and `anypoint-mq` publishes and publish-consumes,
  `file:write`, `sftp:write`), and only when their `body` or `content` is `#[payload]`, the default.
- A `log-request` is remembered while it runs, at most 10,000 at once; past that the eldest is
  forgotten, with one warning, and a call inside it has automatic events as well. An `async` written
  inside a `log-request` that calls after the scope ended is traced.
- A flow called with DataWeave `lookup()` is not seen as a reference: a start or end logged there
  may not replace the automatic one (not tried).
- What the connector keeps in memory (flow starts, business keys, traced executions) assumes one
  application. With the dependency declared in a Mule domain, its applications would share it:
  not supported, not tried.
- A `tenavu.trace.peers` name is not applied when `config-ref` is an expression.
- Only APIkit's `apikit:router` is followed; the APIkit for SOAP router was not tried.
- Mule calls the listener on the flow's thread (the start of a flow on the HTTP I/O thread): the
  event is built and masked there. Use an asynchronous appender; the cost is in
  [Performance](performance.md#automatic-events).
- At most 10,000 executions are traced at once; past that the eldest has no automatic end, with one
  warning.

## What the floor does not cover

Masking is a best-effort control over known formats and field names, not a guarantee. Read the
contract's list ("What the floor does not cover"). In short, these can pass:

- a secret held as text under a name that is not a floor name whole (`newPassword=…`, `db_password: …`), a quoted value with no closing quote or cut by a quote that is part of it,
  a quoted value over 256 characters, the part of an unquoted value past 256 or of a header line past 512, an XML element with a child element or with attributes over 256 characters,
  a nested object after a floor name, a header line written with `=` (a map's `toString`). The floor detector `secret_assignment` does find `client_secret=…`, `password: …`,
  `<password>…</password>` (also with attributes or CDATA), an `Authorization` or `Cookie` header line, and the same inside a JSON text held as a string; it replaces the name and its value
  together with `[REDACTED]`, and an unquoted value takes up to the next space, quote, `&`, `<` or `>`, so `{"pin":1234,"id":1}` loses its shape;
- field names in `content` and `payload` that only contain a floor name (`newPassword`, `authToken`);
- a card number glued to other digits, or split by anything but a single space, hyphen, tab, no-break space (U+00A0) or narrow no-break space (U+202F);
- an IBAN in lowercase or in groups that are not of four characters (a shorter last group is found), a phone number with parentheses or with more than one separator between digits;
- data used as an object key (only the floor detectors run on keys);
- free text in `body` and `exception.message` that no detector matches;
- compressed IPv6 addresses;
- a floor name that is not the whole of the last dot-separated segments of an attribute key (`app.token.type`, `app.api.key.id`, `app.authToken`);
- a dotted key inside `content` or `payload` (`content.db.password` passes in `default` mode: keys
  there are matched whole).

Also in this engine:

- Some text is masked although it holds no secret: a signed amount or a date after a `+` can be taken for a phone number, and an error type whose namespace is a floor name (`TOKEN:EXPIRED`) becomes `[REDACTED]`.
- Two keys of one object that mask to the same text collide: one survives, and which one is not
  defined.
- Only the types above are accepted; anything else, a structure that contains itself or is deeper
  than 256 levels, and a number over 1000 digits become `"[REDACTED]"`. In maps only that value is
  lost; `maskJson` redacts the whole text when a number is over 1000 digits or the nesting is over
  1000 levels (the JSON reader's limits).
- There is no limit on input size and no time budget for the detectors.
- Top-level attribute keys are returned as given; the engine does not validate them.
- A top-level attribute is removed when its key, or a run of the last dot-separated parts of it,
  is a floor name (`service.token`, `com.acme.api.key`).
- Only exact envelope keys pass whole (`service.name`, `service.version`, `severity_text`,
  `severity_number` among them): do not put application data in them.

## Not verified

What only a runtime or a module that is not here could show.

- This build deploys one application (the MUnit suites), so it no longer proves on a runtime: the
  automatic events through the real notifications and interception, a policy from a company jar, the
  debug session, that an own header list drops the defaults it leaves out ("Own list"), and a
  deployment refused for a wrong setting. They are checked on demand in
  `tenavu/tenavu-tests` (`src/it/tenavu-logger`), which blocks no pull request or tag.

- The error handling of `error` events was tried on Mule CE and on CloudHub 2.0 (4.9.24 LTS and
  4.13.2 Edge: 22 `error` events at WARN and ERROR, 2026-12-08;
  [Verified runtimes](testing.md#verified-runtimes)); no other enterprise runtime.
- `tenavu.upstream.body` was tried with the HTTP connector's errors only; another connector whose
  error carries a response with a status was not tried.

- How Anypoint Studio shows the lists of values (whether a list still takes another text or an
  expression) and the help text: no test here opens Studio.

### The debug session

- A caller that chooses the correlation id, the `client_id` header or the business key turns the
  session on for its own requests, within the cap of 1,000 lines for each value: the value comes in
  the request and no authentication is added here. Keep `until` short and the list of values short.
- The behaviour on a runtime other than Mule CE 4.9.0 and
  [CloudHub 2.0 with 4.9.24](testing.md#verified-runtimes), the cap across replicas (each instance
  counts its own lines) and with the start an APIkit router holds (the start held for a flow that writes its own
  was run in an application; no application ran a router with a session).
