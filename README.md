# tenavu-logger

Structured logging for Mule 4, part of the tenavu family: a Mule extension (Java SDK) that writes
one event per log record, masked before it is written, as one line of JSON or as a line for people.
Each trace point of a flow fills its own context from the Mule event, so you write the trace point
and the message. A business key finds the events of one record across applications
([business trail](#the-business-trail)), and the end of each execution
says what it did and where it failed ([execution summary](#execution-summary)). It follows the
[tenavu contract](https://github.com/tenavu/tenavu-contract/blob/5596b5b/docs/contract.md)
(commit `5596b5b`, the pin of the files copied here; see [Build](#build)).

**Status: nothing is published.** Build it from source.

## Installing

Needs Mule 4.9 or later and Java 17. After `mvn clean install` here, add to the application's
`pom.xml`:

```xml
<dependency>
  <groupId>com.tenavu</groupId>
  <artifactId>tenavu-logger-connector</artifactId>
  <version>1.0.0-SNAPSHOT</version>
  <classifier>mule-plugin</classifier>
</dependency>
```

XML prefix `tenavu-logger`, namespace `http://tenavu.com/schema/mule/tenavu-logger`. There is no
configuration element to declare. With the dependency alone, a property turns on
[automatic events](#automatic-events) for flows and outbound calls.

## Dependencies

The connector brings two libraries into your application, and they have no Maven dependencies of
their own:

| Library | Version | Licence | Used for |
|---|---|---|---|
| [`com.fasterxml.jackson.core:jackson-core`](https://central.sonatype.com/artifact/com.fasterxml.jackson.core/jackson-core) | 2.23.0 | Apache-2.0 | reading and writing JSON |
| [`org.snakeyaml:snakeyaml-engine`](https://central.sonatype.com/artifact/org.snakeyaml/snakeyaml-engine) | 3.2 | Apache-2.0 | reading the data policy and pack files |

The `jackson-core` jar also carries code from other projects, under their own licences: a copy of
FastDoubleParser (MIT, with parts under the Boost Software License 1.0) and of Schubfach (MIT). Its
licence files are in the jar's `META-INF/`.

A test of the build fails when this table differs from what Maven resolves for the connector. To see
it from your side, open your application's packaged jar: the libraries are under `repository/`.

The Mule runtime provides the rest (the Mule and SDK APIs, `mule-core`, SLF4J): the connector
compiles against them and does not ship them, so their versions, and their security fixes, are those
of your runtime.

## Operations and scope

| Operation | What it does |
|---|---|
| `tenavu-logger:log` | writes one event; the Mule message is not changed |
| `tenavu-logger:log-to-target` | writes the same event and returns its JSON as `application/json`, also when the level is not enabled. Use `target`: without it the event replaces the payload |
| `tenavu-logger:log-request` | a scope around an outbound call: see [below](#the-scope-around-an-outbound-call) |

A flow writes the trace point and the message; the rest comes from the Mule event:

```xml
<flow name="post:\orders:orders-config">
    <tenavu-logger:log tracePoint="server.start" message="Order received" eventName="orders.order_received"/>
    <!-- ... -->
    <error-handler>
        <on-error-propagate>
            <tenavu-logger:log tracePoint="error" level="ERROR" message="Order failed"/>
            <tenavu-logger:log tracePoint="server.end" message="Order answered"/>
        </on-error-propagate>
    </error-handler>
</flow>

<tenavu-logger:log-to-target level="ERROR" message="#[error.description]" target="event"/>
```

| Parameter | Event field | Note |
|---|---|---|
| `level` | `severity_text`, `severity_number` | `TRACE`, `DEBUG`, `INFO` (default), `WARN`, `ERROR`; anything else is `INFO`, with a warning |
| `message` | `body` | required; null or empty gives an empty body |
| `eventName` | `otel.event.name` | lowercase and dotted; `tenavu.audit` is refused |
| `tracePoint` | `tenavu.trace_point` | one of the nine [trace points](#trace-points). `log` leaves `client.start`, `client.end` and `producer.send` out, with a warning: the scope writes them. Any other value is left out, with a warning |
| `processStage` | `tenavu.process.stage` | lowercase snake_case: `CARD_AUTHORISATION` and `Card Authorisation` become `card_authorisation` (contract section 1, "Process stage"); pass ASCII: any other letter becomes `_`, and a value with no ASCII letter or digit left is dropped, with a warning |
| `outcome` | `tenavu.outcome` | lowercase snake_case. `server.end` and `consumer.end` compute it when you give none (contract section 1, "Outcome"); yours wins |
| `loggerCategory` | no field | the logger of the event, `tenavu.logger.<loggerCategory>`, in place of the one of its trace point: see [categories](#categories). A text or a `${property}`, never an expression |
| `outcomeCategory` | `tenavu.outcome_category` | `business` or `technical`, only on `server.end` and `consumer.end`; computed when you give none; see [outcome category](#outcome-category). Any other value or trace point is ignored, with a warning |
| `businessKey` | `tenavu.business.key` | the record the execution is about, only on `server.start` and `consumer.start`; a literal or an expression; see [business key](#business-key) |
| `content` | `tenavu.content` | read by its media type, see below. An expression |
| `attributes` | top-level fields | a map with dotted keys; `tenavu.*`, `otel.*`, `trace_id`, `span_id`, the fields the operation fills (including the ones of the trace point) and what the event schema rejects are left out, with a warning |
| `payload` | `tenavu.payload` | Advanced tab, default `#[payload]`. Its size and media type fill the trace point's fields without reading it; its value is read only on `server.*` and `consumer.*` at `TRACE` or `DEBUG` with `tenavu.payload.enabled=true`. An expression |
| `messageAttributes` | | Advanced tab, default `#[attributes]`: the attributes of the message, read for the fields of `server.start` (an HTTP request) and `consumer.start` (a VM message), and for the [business key received](#business-key) |
| `error` | | Advanced tab, default `#[error]`: read on `error`, `server.end` and `consumer.end`, where it is also the error of the [execution summary](#execution-summary) |
| `status` | `http.response.status_code` | Advanced tab, default `#[vars.httpStatus]`, used on `server.end`: a whole number from 100 to 599, or a string of three digits. Anything else is left out, with a warning. Set the variable in the flow, or give `status` |
| `target`, `targetValue` | | `log-to-target` only, as in any Mule operation |

The event also holds `timestamp`, `service.name` (the application name), `service.version`,
`deployment.environment.name`, `tenavu.contract.version`, `tenavu.correlation_id`,
`tenavu.api.layer` and `tenavu.business.key` (see [business trail](#the-business-trail)),
`tenavu.flow.name` (in a sub-flow, the sub-flow's name), `tenavu.masked_fields` and
`tenavu.truncated`. It is written to the logger of its [category](#categories), a child of
`tenavu.logger`, at its level, as the whole log message, so the application's `log4j2.xml` decides
level and destination. The operations' own
warnings go to the logger `com.tenavu.logger`, once per operation element, field and rule.

### Trace points

`tenavu.trace_point` says where in the flow an event was written (contract section 1, "Trace
points"). The column "Fills" lists what this connector adds by itself when the runtime already holds
it; a field it does not hold is left out, never guessed.

| Trace point | Written by | Fills |
|---|---|---|
| `server.start` | `log` | `http.request.method`, `http.route`, `tenavu.client.id` (the header `client_id`), `http.request.body.size`, `tenavu.media_type` |
| `server.end` | `log` | `http.response.status_code`, `http.response.body.size`, `tenavu.media_type`, `tenavu.duration_ms` (the flow's), `tenavu.outcome`, `tenavu.outcome_category` when the outcome is not `success`, [`tenavu.summary`](#execution-summary) |
| `consumer.start` | `log` | `tenavu.trigger`; for a messaging source `messaging.system.name` and `messaging.message.body.size`; `messaging.destination.name` for a VM listener only; `tenavu.media_type` |
| `consumer.end` | `log` | `tenavu.duration_ms` (the flow's), `tenavu.outcome`, `tenavu.outcome_category` when the outcome is not `success`, [`tenavu.summary`](#execution-summary) |
| `client.start` | `log-request` | `tenavu.connector`, `server.service.name`, the call's location, `tenavu.media_type`, for `http` `http.request.body.size`, and the [fields per connector](#fields-per-connector) known before the call |
| `client.end` | `log-request` | `tenavu.connector`, `server.service.name`, the call's location, `tenavu.duration_ms`, `error.type` when the call failed, and the [fields per connector](#fields-per-connector); for `http` also `http.response.body.size` |
| `producer.send` | `log-request` | `tenavu.connector`, `server.service.name`, the call's location, `messaging.system.name`, `tenavu.duration_ms`, `error.type` when it failed |
| `internal` | `log` | nothing |
| `error` | `log` | `error.type`, `exception.message` (masked, cut at 500 characters; never for a `DB` error, a `WSC:SOAP_FAULT` or an error with child errors (a composite error, `MULE:COMPOSITE_ROUTING`, from a scatter-gather or a parallel `foreach`) that holds one among them, at any depth (past 32 levels it counts as one): their description repeats a row, a statement, the fault's reason or the message of a route), and the failing processor's location |

The location of a call or of a failing processor is `code.file.path` (the Mule configuration file),
`code.line.number` and `tenavu.component.path` (the path in the flow). It is found in the
configuration, once per processor and failing component, and left out when the runtime does not name it.

An event written at `DEBUG` or `TRACE` also carries, by trace point: on `server.start` the request
headers listed in `tenavu.log.headers` (as `http.request.header.<name>`) and `url.query`, with the
value of every parameter that has a floor name replaced by `REDACTED`; on `client.end` of `http` the
response headers so listed; on `error` `exception.stacktrace` (not for the errors whose `exception.message` is left out, above, whose
stack trace prints the same messages); and, on `server.*`, `consumer.*` and
`client.*` with `tenavu.payload.enabled=true`, `tenavu.payload`. The level is the event's own:
an `error` written at `ERROR` has no stack trace, whatever the logger's level is, and an event at
`INFO` never reads any of these (contract section 1, "DEBUG"; section 2, the floor).

**Duration of a flow.** `server.end` and `consumer.end` take their `tenavu.duration_ms` from the
`server.start` or `consumer.start` of the same Mule event, which the connector keeps in memory (at
most 10,000 at a time, [ADR 6](docs/adr/0006-context-from-default-parameters.md)). An end with no start
has no duration: write the start. Write `server.start` or `consumer.start` in the flow that owns the source: an end in a flow reached by `flow-ref` finds its caller's start, but a start written in a referenced flow is not found by an end in its caller. The map is touched whatever `level` is, so a disabled `server.end`
still forgets its start.

**Light by rule.** The default expressions are plain references: nothing is read until the trace
point needs it, and at `INFO` nothing of the payload is read. [Performance](docs/performance.md)
has the cost per event.

### Switching the context off

A parameter set to `#[null]` hands the operation nothing to read, and the fields that came from it
are left out; the event stays valid:

```xml
<tenavu-logger:log tracePoint="server.start" message="Order received"
    messageAttributes="#[null]" payload="#[null]"/>
```

`messageAttributes="#[null]"` leaves out the `http.*` fields, `messaging.destination.name`, the client id and the received business key (`tenavu.trigger` and `messaging.system.name` come from the flow's source),
`payload="#[null]"` the size and media type, `error="#[null]"` the fields of `error` (and a flow is
then `success` on `server.end` by its status alone) and `status="#[null]"` the status. Each is
independent.

### One line of JSON

Every event goes to `tenavu.logger` or a child of it as one line of JSON, after masking and the
size limit (contract section 1, "One line of JSON"); there is no other rendering. To read a line, copy it and
pretty-print it (`jq .`). The connector never writes to the log4j2 thread context (MDC): CloudHub
2.0 appends the thread context to every line, so fields there would repeat the whole event. Mule's
own `correlationId` stays there, as the runtime puts it.

### Categories

Each event goes to a child of `tenavu.logger` (contract section 1, "Categories"), so a level can be
set for one kind of event:

| Trace point | Logger |
|---|---|
| `server.start`, `server.end` | `tenavu.logger.server` |
| `consumer.start`, `consumer.end` | `tenavu.logger.consumer` |
| `client.start`, `client.end` | `tenavu.logger.client.<connector>`, such as `tenavu.logger.client.http` |
| `producer.send` | `tenavu.logger.producer.<connector>`, such as `tenavu.logger.producer.jms` |
| `internal` | `tenavu.logger.internal` |
| `error` | `tenavu.logger.error` |
| none, or one the event does not keep | `tenavu.logger` |

`<connector>` is the event's `tenavu.connector`; a scope that wraps no connector operation uses
`tenavu.logger.client`. A level on `tenavu.logger` still sets them all, and a child's own level
wins:

```xml
<Loggers>
    <AsyncLogger name="tenavu.logger" level="INFO"/>
    <!-- Headers and, where enabled, payloads of the HTTP calls only, masked. -->
    <AsyncLogger name="tenavu.logger.client.http" level="DEBUG"/>
</Loggers>
```

A level in the configuration only lets an event through: the event's own `level` still says how it
is written, so `DEBUG` extras need a call or an operation written at `level="DEBUG"`. Whether an
event is written, and what is read only for `DEBUG` and `TRACE`, follows the level of the event's
own logger. `log-to-target` returns the event whatever that level is.

**Your own category.** `loggerCategory="orders.payment"` on `log`, `log-to-target` or `log-request`
replaces the whole suffix: `tenavu.logger.orders.payment`, for both events of the scope. It is words
of `a-z`, `0-9`, `_` and `-` joined by `.`, at most 64 characters; another value is ignored, with a
warning that does not repeat it, and the event goes to the logger of its trace point. It takes a
text or a `${property}`: an expression stops the deployment, because a log pattern writes the logger
name and no masking reaches it. A text that only holds `#[` further on (`orders.#[...]`) is not an
expression to Mule: it deploys, is never evaluated and is ignored like any other invalid value. The event has no field for it, and it is not `outcomeCategory`. A
pattern with `%c` shows the child's name.

### DEBUG headers

`tenavu.log.headers` (default `content-type,accept,user-agent,x-correlation-id`) lists the headers
that `DEBUG` adds, compared without regard to case; a floor name in it (`authorization`) never goes
through. A name with a character other than letters, digits, `-` and `_`, or an empty entry, fails
the deployment.

### On CloudHub 2.0, keep the events going to the root logger

A `log4j2.xml` may give the events a console appender of their own, to write the JSON without the
text around it:

```xml
<AsyncLogger name="tenavu.logger" level="INFO" additivity="false">
    <AppenderRef ref="OwnConsole"/>
</AsyncLogger>
```

In an application on CloudHub 2.0 (Mule 4.9.17 LTS, 2026-12-04, before the categories) this configuration lost every
event: none reached the application's logs and nothing reported an error. Without the appender and
without `additivity`, the events went to the root logger (there, a console appender on
`SYSTEM_OUT`), all of them arrived, and the message of each log entry was the JSON alone. No other
appender type or combination was tried. Set only the level of `tenavu.logger`:

```xml
<AsyncLogger name="tenavu.logger" level="INFO"/>
```

The same goes for a child: give a category its level, with no appender and no `additivity="false"`.

The [example application](https://github.com/tenavu/tenavu-examples) has a
[`log4j2.xml`](https://github.com/tenavu/tenavu-examples/blob/main/payments-app/src/main/resources/log4j2.xml)
written this way.

## The scope around an outbound call

```xml
<tenavu-logger:log-request eventName="orders.stock_request" peer="stock-api">
    <http:request method="GET" config-ref="stock" path="/stock"/>
</tenavu-logger:log-request>
```

`tenavu-logger:log-request` writes a `client.start` event, runs the processors inside it and writes
a `client.end` event with `tenavu.duration_ms`. When the first operation inside it is the `publish`
of `jms`, `anypoint-mq`, `amqp`, `vm`, `kafka` or `ibm-mq`, it writes one `producer.send` after the
call instead of the pair. When the processors fail, the second event is written at `ERROR`, whatever
`level` is and even if the flow handles the error later, with the Mule error type in `error.type`;
the error's description is not written, and the same error goes on to the flow's error handling.
One exception: when a connection fails inside the scope (a broker that is down, a wrong password),
Mule would give the error the scope's own type, `TENAVU-LOGGER:CONNECTIVITY`. The scope passes it on
with the type the call raised instead (`JMS:CONNECTIVITY`, `SFTP:INVALID_CREDENTIALS`), so an
`on-error` of that type handles it. Its description is the connection's message, as without the
scope, and its failing component is the scope, not the operation inside it, as Mule set it before.

At its first execution the scope finds the first operation inside it (depth first) whose prefix is
not `mule`, `ee` or `tenavu-logger`: its prefix is `tenavu.connector` and its place in the
configuration the call's location. A scope that wraps only `set-payload` has neither.

| Parameter | Note |
|---|---|
| `level` | the level of a call that succeeds; `INFO` by default |
| `loggerCategory` | the logger of both events, in place of the connector's: see [categories](#categories) |
| `message` | the `body` of both events; absent or empty: `Request started`, then `Request finished` or `Request failed` (`Message sent` or `Message not sent` for a publish) |
| `eventName`, `processStage` | as in the operations |
| `peer` | `server.service.name`: the logical name of what is called, given by you |
| `payload` | Advanced tab, default `#[payload]`: what the call sends, for `http.request.body.size` and `tenavu.media_type`, and at `DEBUG` its masked value; with another value, a `db` operation with a `target` can no longer tell an earlier call's row count from its own |
| `messageAttributes` | Advanced tab, default `#[attributes]`: the attributes before the call, to tell whether those after it are the call's own (an operation with a `target` leaves them as they were); with any other value than the default, an operation with a `target` can no longer tell an earlier call's attributes from its own |
| `attributes` | as in the operations, but only as an expression (a scope takes no child element); `error.type` and the fields the scope fills are left out too |
| `target`, `targetValue` | as in any Mule scope: the result goes to the variable, the message stays as before, and variables set inside the scope are lost |

- The parameters are read once, before the call, and both events hold the same values.
- `client.end` reads the result's attributes only when they are the call's own (see
  [Fields per connector](#fields-per-connector)). For `http` it reads `http.response.body.size`, and
  at `DEBUG` the response headers listed in `tenavu.log.headers` and, with
  `tenavu.payload.enabled=true`, the masked response body.
- At `DEBUG` with payloads enabled the scope reads the bodies of the call: a body that is not
  repeatable becomes `[REDACTED]` with a warning, and the flow still reads the whole response.
- The scope writes no `content` and no `tenavu.outcome`.
- A scope that wraps more than one operation of `http`, `wsc`, `db`, `jms`, `file` or `sftp`
  writes only the fields per connector known before the call, of the first one, reads nothing from
  the result or the error (no response size or headers either), and warns once, naming
  `log-request`: the result is the last operation's, and the fields would mix two calls.

### Fields per connector

What `log-request` adds by itself per connector (contract section 1, "Fields per connector"), from
the call's own result or error, never from what the message held before it:

| Connector | Before the call | After a call that succeeded | After a call that failed |
|---|---|---|---|
| `http` | | `http.response.status_code` | `http.response.status_code` of the response that failed; none when no response came |
| `wsc` | `rpc.system.name` `soap` | the transport's `http.response.status_code` | `rpc.status_code` (the local part of the fault code), `tenavu.soap.fault.subcode` (SOAP 1.2) |
| `db` | `db.operation.name` (the element, as written: `select`, `bulk-insert`) | `tenavu.db.affected_rows` for `insert`, `update` and `delete` | `db.response.status_code` (the SQLSTATE), `tenavu.db.vendor_code` (left out when it is 0) |
| `jms` `consume` | `messaging.system.name` `jms` | `messaging.destination.name`, `messaging.message.id`, `tenavu.messaging.redelivered`, `tenavu.messaging.delivery_count` | |
| `file`, `sftp` `read` | | `file.size` | |

- At its first execution the scope reads, once, the wrapped operation's declared output attributes
  type from the runtime's extension model ([ADR 9](docs/adr/0009-declared-attributes-type.md)). An
  operation that declares none (`file:write`, `sftp:write`, `jms:publish`, every `db` operation)
  has its message's attributes never read: they are still the previous call's, or null. A declared
  class (`HttpResponseAttributes`, `SoapAttributes`, `FileAttributes`) is read only when the
  attributes after the call are of that class, a subclass or a class that implements it.
  `jms:consume` declares no class: its attributes are read whenever they are another object than
  `messageAttributes` (a message with none before the call included).
  Whatever the type, attributes that are the same object as `messageAttributes`, and a DB result
  that is the same object as `payload`, are never read: an operation with a `target` leaves the
  message as it was. When the model cannot be read, only `http`'s attributes are read, as before.
- Never written, at any level: a statement or its values, a DB exception's message, a fault's
  reason or detail, JMS user properties (except the one named for the
  [business key](#business-key), read at `consumer.start`), a file's path or name. An `attributes` entry
  `db.query.text`, or `file.path`, `file.name` or `file.directory` on an event at `INFO` or above,
  is left out with a warning.
- A publish writes `producer.send` with its own `messaging.system.name` and none of these fields:
  the result of `jms:publish` holds neither the destination nor the message id.
- What these rules do not cover: an error the application re-typed in an `on-error`,
  `MULE:RETRY_EXHAUSTED` around a database error, a `FILE:` or `SFTP:` error whose description names
  the path, and what the application itself passes in `attributes` or `content`.
- The duration covers everything inside the scope, so keep only the call there.
- Inside `until-successful`, each attempt writes its own pair of events.

## The business trail

Three fields say which API-led layer wrote an event, which record it is about and who has to act on a
failure (contract section 1, "API layer", "Business key" and "Outcome category").

### API layer

Set the property `tenavu.api.layer` to `experience`, `process` or `system`: every event of the
operations and the scope then holds `tenavu.api.layer`. Absent or empty, the field is left out. Any
other value, compared exactly, fails the deployment.

### Business key

Give the key once, at the start of the flow:

```xml
<flow name="orders-main">
    <http:listener config-ref="api" path="/orders"/>
    <tenavu-logger:log-to-target tracePoint="server.start" message="Order received"
        businessKey="#[payload.orderId]" target="start"/>
    <flow-ref name="create-order"/>
    <tenavu-logger:log tracePoint="server.end" message="Order answered"/>
</flow>
```

From there, every event of the same execution holds `tenavu.business.key`: private flows and
sub-flows, routers and their routes, `foreach`, `async` blocks (also after the end), error handlers
and the scope. An execution is one Mule event received by one source, inside one application.

**Log the start in the flow that owns the source, once.** A key taken in a flow reached by `flow-ref`
(an APIkit implementation flow too, expected to behave the same; not verified) is not given to its
caller. A second `server.start` or `consumer.start` of the same Mule event (in a sub-flow, a `try` or
the same flow) replaces the key when it has a usable `businessKey`; without one, the key already held
stays.

- **Value:** a string, a boolean or a whole number (`1042.0` is `1042`), with spaces, tabs and line
  breaks removed from both ends, of 1 to 128 characters (code points). Anything else is left out,
  with a warning that does not hold it; a key is never cut.
- **Data:** the floor and the detectors in effect run on it. A key they would change (a card number,
  an e-mail address) is not written at all, in clear or masked: the start records
  `tenavu.business.key` in `tenavu.masked_fields`, and the received key is not used instead. Use the
  identifier of a record, never personal data; a number of 13 to 19 digits can pass for a card number,
  so give such an identifier a prefix with a letter.
- **Received:** without a usable `businessKey`, `server.start` adopts the request header
  `x-tenavu-business-key` (any case; not when it arrives twice, nor when it holds a comma, as an intermediary may fold a repeated header into `A, B`; the same holds for the property) and `consumer.start` the JMS user
  property `tenavu_business_key`, unless the execution already holds a key. Your `businessKey` wins.
  The property `tenavu.business_key.adopt` (`true` or `false`) switches adopting; absent, it is on,
  **except on the `experience` layer**, where the callers are outside the company.
- **Only at the start:** `businessKey` on another trace point is ignored, with a warning, and an
  `attributes` entry named `tenavu.business.key` is left out. An id created during the flow cannot
  become the key.

### Sending the key on

The connector changes no outbound call. Add one line to each call that should carry the key, with the
value the start's event holds, never a received header read by you (the connector may not have
adopted it):

```xml
<http:request method="POST" config-ref="stock" path="/reservations">
    <http:headers>#[TenavuLogger::businessHeaders(vars.start.'tenavu.business.key')]</http:headers>
</http:request>

<jms:publish config-ref="broker" destination="orders">
    <jms:message>
        <jms:properties>#[TenavuLogger::businessProperties(vars.start.'tenavu.business.key')]</jms:properties>
    </jms:message>
</jms:publish>
```

`TenavuLogger::businessHeaders(value)` gives `{"x-tenavu-business-key": value}` and
`TenavuLogger::businessProperties(value)` `{"tenavu_business_key": value}`; join them to your own with
`++`. Both give `{}`, never an error, when there is nothing to send: no value, a value the rule leaves
out, one with a comma (a receiver does not adopt it), one with a character outside printable ASCII, or one the floor or a neutral detector matches. A
function does not see your policy or a pack: do not use as a key a value only a pack protects.

| Connector | Sent with | Adopted at |
|---|---|---|
| HTTP | `businessHeaders` in the request headers | `server.start` |
| JMS | `businessProperties` in the message properties | `consumer.start` |
| VM | nothing: VM has no message properties | never |
| AMQP, Anypoint MQ, IBM MQ, Kafka, batch | not verified | not verified |

### Outcome category

On a `server.end` or `consumer.end` whose `tenavu.outcome` is not `success`,
`tenavu.outcome_category` is the first of: your `outcomeCategory`; `business` for an outcome other
than `failure` (`not_found`, `denied`, one of your own); `business` for a `server.end` answered 400 to
499 other than 401, 403, 407, 408 and 429; else `technical`.

## Execution summary

`server.end` and `consumer.end`, written by hand or automatic, carry `tenavu.summary`: one line that
says what the execution did and where it failed (contract section 1, "Summary", which owns the shape
and the rules). It is on by default; `tenavu.summary.enabled=false` turns it off.

```json
"tenavu.summary": {
  "stages": ["payment_received", "card_authorisation"],
  "calls": [
    {"tenavu.connector": "http", "server.service.name": "payments-api", "http.response.status_code": 201,
     "tenavu.duration_ms": 12, "tenavu.component.path": "post-orders/processors/1",
     "code.file.path": "orders.xml", "code.line.number": 31}
  ],
  "error": {"error.type": "MULE:EXPRESSION", "tenavu.component.path": "post-orders/processors/3",
            "code.file.path": "orders.xml", "code.line.number": 48}
}
```

| Part | Holds |
|---|---|
| `stages` | the `processStage` of the execution's `log`, `log-to-target` and `log-request`, in order; a stage equal to the one before it is there once; the end's own is not added |
| `calls` | one entry for each call of a `log-request` or of the [automatic calls](#automatic-events), publishes included, in the order they finished: `tenavu.connector`, `server.service.name`, `tenavu.duration_ms`, `error.type`, `tenavu.component.path`, `code.file.path`, `code.line.number`, and `http.response.status_code`, `db.response.status_code` or `rpc.status_code`. What a call does not give is left out |
| `error` | the error the end is given (the `error` parameter of a hand-written end; the one that left the flow on an automatic end): `error.type`, `tenavu.component.path`, `code.file.path`, `code.line.number`, and `causes` for the errors of a `scatter-gather` and others with child errors |

- **Which end.** The first end with a `tenavu.duration_ms` carries it, also when its level is not
  enabled, and releases it; an end with no start the connector saw has none, and neither does an
  execution with nothing to say. As with the duration, write `server.start` or `consumer.start` in
  the flow that owns the source, or turn automatic flows on. The summary then covers the flow, the
  flows it calls, parallel branches and error handlers that ran before the end.
- **Below the level.** Stages and calls are recorded also when their own events are not written:
  with `tenavu.logger.client` at `WARN` the end still lists the calls that succeeded.
- **Limits.** At most 20 stages, 20 calls and 5 causes; the rest are counted in `stages_omitted`,
  `calls_omitted` and `causes_omitted`, and a failed call takes the place of a successful one. A path
  over 256 characters, or another string over 64, is left out, never cut.
- **Size.** On an event over 7168 bytes, after the payload, content and stack trace, the stages go,
  then the successful calls, the other calls, the causes and then the whole summary.
- **Memory.** At most 20,000 stages and calls are held across executions; past that the eldest
  execution loses its summary, with one warning. At the bound that is about 8 to 30 MB of heap
  ([measured](docs/performance.md#execution-summaries-held)).
- **Data.** The floor and the detectors run on every string of the summary when the end is built
  (strict mode, `allow`, `fields` and names do not apply); a masked value adds `tenavu.summary` to
  `tenavu.masked_fields`. Values are held in memory as given until then.
- **One for each execution.** After the end that carried it, or after it was dropped, no other end
  of that execution has one, from any start of it still held. Once none is held, the connector
  remembers the last 1,000 such executions: a start made later than that (in an `async` block or a
  referenced flow that runs after 1,000 other executions had theirs) can carry a summary of part of
  the execution.
- A summary that cannot be recorded or built is left out, with a warning; the flow is not changed.

What it does not say:

- **No message.** Never a description, a message or a stack trace of any error: they quote values,
  URLs and file paths. Write an `error` event for the message.
- **Handled errors.** On an automatic end, an error that an `on-error-continue` handled did not leave
  the flow: a failed call still shows its `error.type` in `calls`, but there is no `error`, and a
  handled error of anything else leaves no trace. An end logged inside the handler has it.
- **Only the calls the connector sees.** A call outside `log-request`, with automatic calls off or
  its connector not traced, is not listed.

## Debug one request

The detail of `DEBUG` for one request, for a limited time, without lowering the level of the whole
application (contract section 1, "Debug session", which owns the behaviour). For each event of a
request that matches, the connector writes one more event: the same trace point and fields, severity
`DEBUG`, `tenavu.debug_session` `true`, and what `DEBUG` adds at that trace point (the headers of
[`tenavu.log.headers`](#debug-headers), `url.query`, the stack trace of an error and, with
`tenavu.payload.enabled=true`, the payload). The original event is the one it was: same level, same
logger, same duration and same [summary](#execution-summary); the extra line has none of them.

```properties
tenavu.debug.correlation_ids=3f6c1c7a-0b1a-4d52-9d4d-1f0e5e6a7b21
tenavu.debug.until=2026-12-06T18:30:00Z
```

| Property | What |
|---|---|
| `tenavu.debug.client_ids` | the `client_id` header of the request, read at its `server.start` |
| `tenavu.debug.business_keys` | the [business key](#business-key) the event carries |
| `tenavu.debug.correlation_ids` | the `tenavu.correlation_id` |
| `tenavu.debug.until` | when the session ends: `YYYY-MM-DDThh:mm:ss`, an optional fraction, `Z` or `+hh:mm` up to 18:00; at most 24 hours ahead |

The first three are comma-separated lists (at most 10 values together; trimmed, empty entries
ignored, a repeat counted once). A session is on when one of them has a value and `until` is a later
instant. With no value nothing changes, and `until` alone is off. A value without `until`, an `until`
that is malformed or more than 24 hours ahead, or more than 10 values fails the deployment (the
message names the property, never a value); an `until` in the past leaves the session off with one
warning, so an application that restarts after the end of its session starts as it was.

- **The logger.** The extra lines go to `tenavu.logger.debug` and are written only when that logger
  has `DEBUG` enabled. Raise it at the same time as the properties, in the `log4j2.xml` (or, where the
  platform allows, in Runtime Manager): `<Logger name="tenavu.logger.debug" level="DEBUG"/>`. With a
  session on and the logger below `DEBUG` the deployment warns once and nothing is read or counted.
  The word `debug` (and `debug.*`) is reserved: as `loggerCategory` it is ignored, with a warning.
  With no session this is one check of a flag.
- **What matches.** The correlation id; the business key the event carries (from the event that
  takes it on, as in the [business trail](#the-business-trail): the events before it do not match);
  or the `client_id` read at the `server.start`, written by hand or automatic, also when that start is
  not written because its category is below `INFO`, or is held. The client is compared as the
  header holds it, before the data policy; a header sent twice gives no match. A request to a flow
  with no `server.start` does not match by client. A matched execution keeps its match across
  `flow-ref` and `async`; the mark is held in the memory of the business keys and goes with its
  [limits](#limits).
- **No empty line.** None for an original written at `DEBUG` or `TRACE`, and none when `DEBUG` adds
  no field (an `internal` event with no headers and no payload).
- **It takes nothing.** It starts, records and releases nothing: not the duration, not the summary
  and not the business key. `log-to-target` never returns it.
- **Automatic events.** The extra line of an automatic `client.start` has the payload only when the
  sending parameter in the XML is written as the literal `#[payload]` (`<http:body>#[payload]</http:body>`:
  `#[ payload ]`, an expression, or a body left out has none, whatever the default); the payload of
  a call is read only for a connector that is not `db` and that the connector knows (`tenavu.connector`
  present); a failed `client.end` has its response headers and no payload; no automatic event has a
  stack trace.
- **Data.** Masked and sized as any `DEBUG` event; the payload is the first field dropped for size.
  A stream that is not repeatable is not read. A failure while matching or writing leaves the extra
  line out, with a warning that names only the class; the flow and the original are unchanged.
- **Cap.** At most 1,000 extra lines for each value in a running instance (a line counts for each
  matched value below its cap, and is refused only when all of them are stopped). A value that
  reaches it warns once, and the others go on. A line a filter drops afterwards still counts. A held
  start asks for the gate and the cap again when it is written.

### What is not verified

- A level set for `tenavu.logger.debug` in Runtime Manager on CloudHub 2.0 (the build changes the
  category at run time on Mule CE 4.9.0 only).
- A caller that chooses the correlation id, the `client_id` header or the business key turns the
  session on for its own requests, within the cap of 1,000 lines for each value: the value comes in
  the request and no authentication is added here. Keep `until` short and the list of values short.
- The behaviour on a runtime other than Mule CE 4.9.0, across replicas (each instance counts its
  own lines) and with the start an APIkit router holds (the start held for a flow that writes its own
  was run in an application; no application ran a router with a session).

## Automatic events

The dependency and one property give the start and end of flows, and the events of outbound calls,
with no element of the connector in the application (contract section 1, "Automatic events", which
owns the behaviour). Both switches are off by default, and with both off nothing is required,
listened to or intercepted.

```properties
tenavu.environment.name=prod
tenavu.trace.flows.enabled=true
tenavu.trace.calls.enabled=true
# Optional:
tenavu.trace.flows.exclude=health-flow,ping-flow
tenavu.trace.calls.connectors=http,db
tenavu.trace.peers.Payments_HTTP=payments-api
```

| Property | What |
|---|---|
| `tenavu.trace.flows.enabled` | `true` or `false` (default, also when empty): the start and end of every execution a flow's own source starts. Another value fails the deployment |
| `tenavu.trace.calls.enabled` | the same, for outbound calls |
| `tenavu.trace.flows.exclude` | flow names with no automatic flow event, comma-separated. Calls inside them are still traced |
| `tenavu.trace.calls.connectors` | which connectors' calls are traced, of `http`, `wsc`, `db`, `jms`, `vm`, `anypoint-mq`, `sftp`, `file`; empty or absent means all. Another name fails the deployment |
| `tenavu.trace.peers.<config-ref>` | `server.service.name` of the calls that use that configuration; without it the field is left out |

With a switch on, the connector loads the properties and the data policy as the operations do (so
`tenavu.environment.name` is required) and writes one INFO line to `com.tenavu.logger` at
deployment: `tenavu-logger: automatic events are on for flows and the calls of ...`. **If that line
is absent, nothing automatic is written.**

What is written:

- **Flows.** `server.start` and `server.end` for an `http:listener` source, `consumer.start` and
  `consumer.end` for any other, with the fields of [those trace points](#trace-points), the bodies
  `Flow started`, `Flow finished` and `Flow failed` (at `ERROR`, only when an error left the flow),
  and `vars.httpStatus` as the only status. The business key is taken or adopted at the start, as
  on a hand-written one. A flow reached by `flow-ref` writes none.
- **Calls.** `client.start` and `client.end`, or `producer.send` for a publish, as
  [`log-request`](#the-scope-around-an-outbound-call) writes them around the same call, with no
  `eventName`, process stage or attributes. The call operations are those of the contract's table.
- **Levels.** `INFO`, and `ERROR` for a failure; never `DEBUG`, so none of the
  [DEBUG extras](#debug-headers) whatever the logger's level. The
  [categories](#categories) turn them off or route them.
- **Never twice.** An execution that logs its own `server.start` or `consumer.start` (in its flow,
  a flow it references or the flow an APIkit router dispatches it to) has no automatic start; one
  that logs its own end has no automatic end; a call inside `log-request` has no automatic event.
  So you can write by hand only what you want to add, for example the start with a business key of
  your own, and keep the rest automatic. While a flow may still log its own start, the automatic one
  is held, and written with the time of the beginning as soon as it cannot.

### Limits of the automatic events

- The registration (a `registry-bootstrap.properties` in the extension's jar) is not documented by
  MuleSoft: a runtime upgrade may stop loading it with no error. The sign is the missing deployment
  line ([ADR 10](docs/adr/0010-automatic-events.md)).
- A held start is lost if the process dies before it is written, and a hung execution shows none
  until then. A held start keeps the time of the beginning, so the order of the lines is not the
  order of time. Holding applies only to flows with an APIkit router or that can reach a
  hand-written start (an expression as `tracePoint`, a dynamic `flow-ref` and a configuration that
  cannot be read count as able to; so does a start logged in the application's default error
  handler, for every flow).
- An end logged in an `async` block after the flow ended duplicates the automatic one.
- An `on-error-continue` that sets no `vars.httpStatus` reads as `success`.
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
  [Performance](docs/performance.md#automatic-events).
- At most 10,000 executions are traced at once; past that the eldest has no automatic end, with one
  warning.

## Properties

| Property | Required | What |
|---|---|---|
| `tenavu.environment.name` | yes | `deployment.environment.name`; absent or empty fails the deployment |
| `tenavu.service.version` | no | `service.version` |
| `tenavu.payload.enabled` | no | `true` or `false` (default); any other value fails the deployment |
| `tenavu.api.layer` | no | `experience`, `process` or `system`; any other value fails the deployment; see [API layer](#api-layer) |
| `tenavu.summary.enabled` | no | `true` (default, also when empty) or `false`: whether ends carry the [execution summary](#execution-summary); any other value fails the deployment |
| `tenavu.business_key.adopt` | no | `true` or `false`: whether a received [business key](#business-key) is adopted; default `true`, `false` on the `experience` layer; any other value fails the deployment |
| `tenavu.debug.client_ids`, `tenavu.debug.business_keys`, `tenavu.debug.correlation_ids`, `tenavu.debug.until` | no | a [debug session](#debug-one-request): the values and its end, 24 hours ahead at most; a value with no `until`, or an invalid one, fails the deployment |
| `tenavu.log.headers` | no | the headers `DEBUG` adds; default `content-type,accept,user-agent,x-correlation-id`; see [DEBUG headers](#debug-headers) |
| `tenavu.policy.mode` | no | `default` or `strict`; anything else fails the deployment |
| `tenavu.policy.hash_key` | no | the key of `hash`, read as `secure::tenavu.policy.hash_key` and, when that is absent, as the plain property (a platform's protected property); without it, values are redacted |

The `tenavu.trace.*` properties are in [Automatic events](#automatic-events).

A policy or pack that cannot load fails the deployment. The log says which `tenavu/policy.yaml`
was loaded, or that none was found.

## How content and payload are read

| Media type | Read as |
|---|---|
| `application/json`, `*+json` | JSON, masked by structure |
| `application/java` | maps, lists, strings, numbers, booleans and nulls, masked by structure; anything else (a date, a stream) is `[REDACTED]` at its place |
| `text/plain` | one string |
| anything else (`text/xml`, `application/xml`, `text/json`, CSV) | `[REDACTED]` |

## Limits

- A JSON or text `content` or `payload` over 1 MiB is not parsed and becomes `[REDACTED]`. Java
  values are not bounded: a large one is masked whole on the flow's thread.
- An event is at most 7168 bytes, measured on its JSON; above that
  `tenavu.payload`, `tenavu.content` and `exception.stacktrace` are dropped, in that order, and
  `tenavu.truncated` is `true` (contract section 1, "Size"); then the parts of
  [`tenavu.summary`](#execution-summary) go. At `DEBUG` a real stack trace often
  passes the limit by itself, and then the `error` event is written without
  `exception.stacktrace` and with `tenavu.truncated`: this is the rule working, not a lost event. The
  rest of the event (`error.type`, `exception.message`, the location) is still there.
- A stream that is not repeatable is not read, so that the next processor still can: it becomes
  `[REDACTED]`. Use a repeatable streaming strategy for what you want logged.
- Business keys are kept in memory, for at most 10,000 executions with no end (past that the least
  recently used one is dropped, with one warning, and its later events have no key) and, apart from
  them, the last 1,000 ended ones. An `async` block that logs after more than 1,000 other executions
  ended finds none. An execution that logs no `server.end` or `consumer.end` stays among the first.
- A second [execution summary](#execution-summary), of part of an execution, is possible only from a
  start made when none of that execution's starts is held any more and 1,000 other executions had
  their summary or lost it since.
- The business key does not cross applications by itself: see [sending it on](#sending-the-key-on).
- The media type decides, so check what a source declares. The File connector 1.5.3 gives a
  `.json` file `text/json`, which is not read: set `outputMimeType="application/json"`.
- `content` and `payload` take expressions. A literal (`content="note"`) is read by Mule as the
  name of a global element, and the operation fails: write `content="#['note']"`.
- Mule hands the numbers of `attributes` over as `double`, so a long decimal can arrive already
  rounded. Pass exact numbers as strings.
- `tenavu.correlation_id` is not masked (the contract), and Mule can take it from a caller's
  header: do not accept personal data there.
- `trace_id` and `span_id` are not written: no supported way to read them on 4.9 was found.
- Once the parameters are evaluated, logging does not fail the flow. An expression that fails or
  cannot be coerced is a Mule error of the flow, as anywhere.
- The operations run on Mule's default thread type for them (CPU light), reading included: an
  input close to 1 MiB takes tens of milliseconds of that thread (estimated from ADR 2).
- The platform or the application's `log4j2.xml` may add text around the line.
- The XML schema also lists a `tenavu-logger:config` element, which the Java SDK adds to every
  extension without a configuration. Nothing refers to it; do not declare it.

## Verified runtimes

| Runtime | How |
|---|---|
| Mule CE 4.9.0, Java 17 | `mvn clean verify`: MUnit and the applications of `src/it`; the [execution summary](#execution-summary) on hand-written and automatic ends, with HTTP, VM and DB on H2; the fields per connector with HTTP 1.11.3, Web Service Consumer 2.1.4, DB 1.16.0 on H2 2.2, JMS 1.10.3 on ActiveMQ 5.19 (`vm://`), File 1.5.5 and SFTP 2.7.3 on Apache MINA SSHD; the business trail: the key across private flows, sub-flows, `scatter-gather`, `choice`, `try`, `foreach`, `parallel-foreach`, `until-successful`, `async`, error handlers and the scope, an HTTP and a JMS hop, no key over VM, and the two DataWeave functions; the logger of each event and a level set for one [category](#categories) |
| CloudHub 2.0, Mule 4.9.17 LTS, Java 17 | The two operations, with a throwaway application on 2026-12-03: the event as one line, a company policy from a jar, the hash key as a protected property, and a deployment stopped by an invalid policy. The scope on 2026-12-04, with the [payments example](https://github.com/tenavu/tenavu-examples) and the trace point names of that day (`BEFORE_REQUEST` and `AFTER_REQUEST` are today's `client.start` and `client.end`): 21 events of its requests, all valid against the contract's event schema |

Automatic events: verified on Mule CE 4.9.0 only, by this build (HTTP 1.11.3, VM 2.0.1, DB 1.16.0,
JMS 1.10.3, File 1.5.5 and APIkit 1.13.7). Not verified: their registration and behaviour on Mule
4.10, on 4.11 (a spike ran the registration locally, not this code) and on CloudHub 2.0 (a spike ran
the registration there, not this code); the calls of WSC, SFTP and Anypoint MQ (their operations are
in the table and its vectors, but no application ran them traced); the status of a targeted request
with another HTTP connector version; API Manager autodiscovery.

Not verified: the [debug session](#debug-one-request) on any runtime but Mule CE 4.9.0 in this build,
a level set for `tenavu.logger.debug` in Runtime Manager on CloudHub 2.0, and what a caller can turn on
with its own correlation id, client id or key (capped at 1,000 lines for each value).

Not verified: the execution summary on any other runtime (a spike read the error of a failed flow's
notification on 4.11.0 too, not this code) or CloudHub, from sources other than HTTP, and around
`parallel-foreach`, `until-successful` and APIkit.

Not verified: the business trail on any runtime but Mule CE 4.9.0 in this build (on 4.11.0 only the
function call form ran, in the SW-327 spike) and on CloudHub; the key through an APIkit router; the
key over AMQP, Anypoint MQ, IBM MQ, Kafka and batch, whose connectors or modules cannot be run here
without an enterprise licence or were not measured (SW-341). Not verified either: a level set for one
[category](#categories) on CloudHub 2.0, whether in the `log4j2.xml` or in Runtime Manager (the tests
set it on Mule CE 4.9.0 through log4j's Configurator, not in a configuration file). Also not verified:
the trace points on CloudHub 2.0 (they run on Mule CE 4.9.0 only); the fields per
connector on Mule 4.10 and 4.11, on CloudHub, on EE, with other databases, brokers or JMS 2.x, and
with DB 1.16.3 or WSC 2.2.4 and later (they do not deploy on CE 4.9.0); the OpenTelemetry
export of the JSON line (Mule 4.11 and later, which this build does not run; the contract records a
measurement), reading the hash key from the Secure Configuration Properties module (the lookup order
is covered by a unit test only), any later runtime, more than one replica, and redeploying in place. After a
failed deployment CloudHub 2.0 kept restarting the replica and did not report it as failed
for the ten minutes watched: read the application's log for the reason. The company-jar
mechanism uses an internal runtime API
([ADR 1](docs/adr/0001-policy-on-the-classpath.md)), so check it on each new runtime version.

## The data policy engine

Package `com.tenavu.logger.policy`. It implements contract section 2, and the operations call it.

```java
// Load once. A PolicyException must stop the deployment.
DataPolicy policy = DataPolicy.load(applicationClassLoader, name -> lookUpProperty(name));

Masked content = policy.mask(Section.CONTENT, map);       // maps, lists, strings, numbers, booleans, null
Masked payload = policy.maskJson(Section.PAYLOAD, json);  // JSON text, masked by structure
Masked others  = policy.maskAttributes(topLevelValues);   // body, exception.*, user.id, attributes

content.value();  // a new masked copy; numbers are BigDecimal
content.paths();  // for tenavu.masked_fields: paths, never values, at most 50 per call
```

Masking runs in the calling thread, never changes its input, never throws, and is not
idempotent: do not feed an output through it again. What it cannot mask becomes `"[REDACTED]"`.

Configuration, all optional:

| Where | What |
|---|---|
| `tenavu/policy.yaml` on the classpath | the application policy |
| `tenavu/policies/<name>.yaml` | company policies, named in `extends` |
| `tenavu/packs/<name>.yaml` | company packs, named in `packs`; field names only, and the name needs a `-` (`acme-uk`) |
| `tenavu.policy.mode` | `default` or `strict`; anything else stops the load |
| `tenavu.policy.hash_key` | the key of `hash`; without it, values are redacted |

The `uk` pack ships in the jar and cannot be replaced. Only it and the core have patterns: a listed
company pack with a `detectors` key, even an empty one, stops the load.

In YAML flow style, quote a path that has `[]`: `{ path: "content.items[].email", class: personal }`.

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

## Build

Java 17 and Maven 3.9. Public repositories only (Maven Central and MuleSoft's releases).

```bash
mvn clean verify
mvn clean verify -Punit
mvn clean verify -Pintegration
```

The first runs, in order, the JUnit tests, the MUnit suites of `src/test/munit` on Mule CE, and the
checks of the generated schema and of every line the suites wrote (`SchemaIT`, `EmittedLineIT`). The
second runs only the applications of `src/it` against the installed connector (it installs the
snapshot, and the applications, into the local repository); it takes about three minutes. `-Punit` runs
only the JUnit tests (about ten seconds). CI runs `unit / verify` and the first on every pull
request (`build / verify`) and the second (`integration / verify`) on the
release pull request and on a manual run, since a version is decided there. The ones that need a
property of their own are applications there, because all the suites of the connector's own build
are one application. Each runs once for each set of properties (an invocation), since MUnit runs
once in a Maven session:

| Application | What only an application proves |
| --- | --- |
| `header-list` | an own header list and a hash key as a plain property, with the payload off |
| `debug-session` | the debug session, with and without the payload |
| `automatic-calls`, `automatic-flows`, `automatic-registration` | the automatic events, whose properties are read at deployment |
| `summary` | the execution summary on, and off |
| `company-policy` | a company jar of the policy |
| `fail-automatic-switch`, `fail-debug-session` | a deployment that must fail |

The cost of an event is measured by `mvn -Pbench verify`, which is not part of the build or of CI:
[Performance](docs/performance.md) has the figures and says how to rerun them. JMH is in test scope
of that profile only and is not shipped.

The build and the tests need no credential and no licence: everything comes from public repositories.
`.mvn/maven.config` makes Maven read `.mvn/settings.xml`, which has no server, in place of the
settings of your machine. Run `mvn` from the repository's root; behind a proxy or a mirror of your
own, add `-s <your settings file>`. `mise.toml` pins the local Java and Maven
versions; CI sets its own in the reusable workflow.

CI runs `mvn clean verify`, the contract copies check below, `openspec validate` and `actionlint` on
every pull request. CI accepts only a pinned commit that is on `tenavu-contract`'s `main`. It holds no credential.

The files copied from `tenavu-contract` (the `uk` pack, the schemas, and the masking, pack, trace
point and call vectors) are pinned to the commit in `src/test/resources/contract/commit`, `5596b5b`
(the merge of [tenavu-contract#22](https://github.com/tenavu/tenavu-contract/pull/22)). To check the
copies, with a checkout of that repository:

```bash
scripts/contract-files.sh check ../tenavu-contract
```

## More

- [Architecture](docs/architecture.md)
- [Performance](docs/performance.md)
- [Specifications](openspec/)
