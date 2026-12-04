# tenavu-logger

Structured logging for Mule 4, part of the tenavu family: a Mule extension (Java SDK) that writes
one line of JSON per event, masked before it is written. It follows the
[tenavu contract](https://github.com/tenavu/tenavu-contract/blob/b48fa1c/docs/contract.md).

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
configuration element to declare.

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
| `tenavu-logger:log-to-target` | writes the same event and returns it as `application/json`, also when the level is not enabled. Use `target`: without it the event replaces the payload |

```xml
<tenavu-logger:log message="Order received" eventName="orders.order_received" tracePoint="START"
    content="#[payload]" attributes="#[{'http.request.method': attributes.method}]"/>

<tenavu-logger:log-to-target level="ERROR" message="#[error.description]" target="event"/>
```

| Parameter | Event field | Note |
|---|---|---|
| `level` | `severity_text`, `severity_number` | `TRACE`, `DEBUG`, `INFO` (default), `WARN`, `ERROR`; anything else is `INFO`, with a warning |
| `message` | `body` | required; null or empty gives an empty body |
| `eventName` | `otel.event.name` | lowercase and dotted; `tenavu.audit` is refused |
| `tracePoint` | `tenavu.trace_point` | `START`, `END`, `BEFORE_REQUEST`, `AFTER_REQUEST`, `FLOW`, `EXCEPTION` |
| `processStage` | `tenavu.process.stage` | |
| `outcome` | `tenavu.outcome` | lowercase snake_case |
| `content` | `tenavu.content` | read by its media type, see below. An expression |
| `payload` | `tenavu.payload` | read only at `TRACE` or `DEBUG` with `tenavu.payload.enabled=true`. An expression |
| `attributes` | top-level fields | a map with dotted keys; `tenavu.*`, `otel.*`, `trace_id`, `span_id`, the fields the operation fills and what the event schema rejects are left out |
| `target`, `targetValue` | | `log-to-target` only, as in any Mule operation |

The event also holds `timestamp`, `service.name` (the application name), `service.version`,
`deployment.environment.name`, `tenavu.contract.version`, `tenavu.correlation_id`,
`tenavu.flow.name` (in a sub-flow, the sub-flow's name), `tenavu.masked_fields` and
`tenavu.truncated`. It is written to the logger `tenavu.logger` at its level, as the whole log
message, so the application's `log4j2.xml` decides level and destination. The operations' own
warnings go to the logger `com.tenavu.logger`, once per operation element, field and rule.

### On CloudHub 2.0, keep the events going to the root logger

A `log4j2.xml` may give the events a console appender of their own, to write the JSON without the
text around it:

```xml
<AsyncLogger name="tenavu.logger" level="INFO" additivity="false">
    <AppenderRef ref="OwnConsole"/>
</AsyncLogger>
```

In an application on CloudHub 2.0 (Mule 4.9.17 LTS, 2026-12-04) this configuration lost every
event: none reached the application's logs and nothing reported an error. Without the appender and
without `additivity`, the events went to the root logger (there, a console appender on
`SYSTEM_OUT`), all of them arrived, and the message of each log entry was the JSON alone. No other
appender type or combination was tried. Set only the level of `tenavu.logger`:

```xml
<AsyncLogger name="tenavu.logger" level="INFO"/>
```

The [example application](https://github.com/tenavu/tenavu-examples) has a
[`log4j2.xml`](https://github.com/tenavu/tenavu-examples/blob/main/payments-app/src/main/resources/log4j2.xml)
written this way.

## The scope around an outbound call

```xml
<tenavu-logger:log-request eventName="orders.stock_request" attributes="#[{'http.request.method': 'GET'}]">
    <http:request method="GET" config-ref="stock" path="/stock"/>
</tenavu-logger:log-request>
```

`tenavu-logger:log-request` writes a `BEFORE_REQUEST` event, runs the processors inside it and
writes an `AFTER_REQUEST` event with `tenavu.duration_ms`. When they fail, that second event is
written at `ERROR`, whatever `level` is and even if the flow handles the error later, with the
Mule error type in `error.type`; the error's description is not written, and the same error goes
on to the flow's error handling.

| Parameter | Note |
|---|---|
| `level` | the level of a call that succeeds; `INFO` by default |
| `message` | the `body` of both events; absent or empty: `Request started`, then `Request finished` or `Request failed` |
| `eventName`, `processStage` | as in the operations |
| `attributes` | as in the operations, but only as an expression (a scope takes no child element); `error.type` is left out too, because the scope fills it |
| `target`, `targetValue` | as in any Mule scope: the result goes to the variable, the message stays as before, and variables set inside the scope are lost |

- The parameters are read once, before the call, and both events hold the same values: the events
  never carry a field of the response, such as its status code. Log it with `tenavu-logger:log`.
- The scope writes no `content`, `payload` or `tenavu.outcome`.
- The duration covers everything inside the scope, so keep only the call there.
- Inside `until-successful`, each attempt writes its own pair of events.

## Properties

| Property | Required | What |
|---|---|---|
| `tenavu.environment.name` | yes | `deployment.environment.name`; absent or empty fails the deployment |
| `tenavu.service.version` | no | `service.version` |
| `tenavu.payload.enabled` | no | `true` or `false` (default); any other value fails the deployment |
| `tenavu.policy.mode` | no | `default` or `strict`; anything else fails the deployment |
| `tenavu.policy.hash_key` | no | the key of `hash`, read as `secure::tenavu.policy.hash_key` and, when that is absent, as the plain property (a platform's protected property); without it, values are redacted |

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
- An event is at most 7168 bytes; above that `tenavu.payload`, `tenavu.content` and
  `exception.stacktrace` are dropped, in that order, and `tenavu.truncated` is `true`.
- A stream that is not repeatable is not read, so that the next processor still can: it becomes
  `[REDACTED]`. Use a repeatable streaming strategy for what you want logged.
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
| Mule CE 4.9.0, Java 17 | `mvn clean verify`: MUnit and the applications of `src/it` |
| CloudHub 2.0, Mule 4.9.17 LTS, Java 17 | The two operations, with a throwaway application on 2026-12-03: the event as one line, a company policy from a jar, the hash key as a protected property, and a deployment stopped by an invalid policy. The scope on 2026-12-04, with the [payments example](https://github.com/tenavu/tenavu-examples): 21 events of its requests, `BEFORE_REQUEST` and `AFTER_REQUEST` among them, all valid against the contract's event schema |

Not verified: reading the hash key from the Secure Configuration Properties module (the lookup order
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

- a secret held as text inside a string (`client_secret=…`, XML, JSON inside a string);
- field names that only contain a floor name (`newPassword`, `authToken`);
- a card number glued to other digits, or split by anything but one space or hyphen;
- data used as an object key (only the floor detectors run on keys);
- free text in `body` and `exception.message` that no detector matches;
- compressed IPv6 addresses;
- a floor name that is not the last part of an attribute key (`app.token.type`);
- a dotted key inside `content` or `payload` (`content.db.password` passes in `default` mode: keys
  there are matched whole).

Also in this engine:

- Two keys of one object that mask to the same text collide: one survives, and which one is not
  defined.
- Only the types above are accepted; anything else, a structure that contains itself or is deeper
  than 256 levels, and a number over 1000 digits become `"[REDACTED]"`. In maps only that value is
  lost; `maskJson` redacts the whole text when a number is over 1000 digits or the nesting is over
  1000 levels (the JSON reader's limits).
- There is no limit on input size and no time budget for the detectors.
- Top-level attribute keys are returned as given; the engine does not validate them.
- A top-level attribute is removed when its key, or the last dot-separated part of it, is a floor
  name (`service.token`). A floor name of several parts under a prefix (`com.acme.api.key`) is not
  caught.
- Only exact envelope keys pass whole (`service.name`, `service.version`, `severity_text`,
  `severity_number` among them): do not put application data in them.

## Build

Java 17 and Maven 3.9. Public repositories only (Maven Central and MuleSoft's releases).

```bash
mvn clean verify
```

It runs, in order: the JUnit tests, the MUnit suites of `src/test/munit` on Mule CE, the checks of
the generated schema and of every line the suites wrote (`SchemaIT`, `EmittedLineIT`), and the
applications of `src/it` against the installed connector (it installs the snapshot, and the
applications of `src/it`, into the local repository).

The build and the tests need no credential and no licence: everything comes from public repositories.
`.mvn/maven.config` makes Maven read `.mvn/settings.xml`, which has no server, in place of the
settings of your machine. Run `mvn` from the repository's root; behind a proxy or a mirror of your
own, add `-s <your settings file>`. `mise.toml` pins the local Java and Maven
versions; CI sets its own in the reusable workflow.

CI runs `mvn clean verify`, the contract copies check below, `openspec validate` and `actionlint` on
every pull request. CI accepts only a pinned commit that is on `tenavu-contract`'s `main`. It holds no credential.

The files copied from `tenavu-contract` (the `uk` pack, schemas, masking and pack vectors) are pinned to
the commit in `src/test/resources/contract/commit`. To check the copies, with a checkout of that
repository:

```bash
scripts/contract-files.sh check ../tenavu-contract
```

## More

- [Architecture](docs/architecture.md)
- [Specifications](openspec/)
