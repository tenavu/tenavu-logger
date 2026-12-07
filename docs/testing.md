# Testing and verification

How the connector is built, what each check proves and on which runtimes it was run.

## Build and tests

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
[Performance](performance.md) has the figures and says how to rerun them. JMH is in test scope
of that profile only and is not shipped.

The build and the tests need no credential and no licence: everything comes from public repositories.
`.mvn/maven.config` makes Maven read `.mvn/settings.xml`, which has no server, in place of the
settings of your machine. Run `mvn` from the repository's root; behind a proxy or a mirror of your
own, add `-s <your settings file>`. `mise.toml` pins the local Java and Maven
versions; CI sets its own in the reusable workflow.

CI runs `mvn clean verify`, the contract copies check below, `openspec validate` and `actionlint` on
every pull request. CI accepts only a pinned commit that is on `tenavu-contract`'s `main`. It holds no credential.

The files copied from `tenavu-contract` (the `uk` pack, the schemas, and the masking, pack, trace
point and call vectors) are pinned to the commit in `src/test/resources/contract/commit`, `b6c096e`
(provisional: from the open [tenavu-contract#26](https://github.com/tenavu/tenavu-contract/pull/26)). To check the
copies, with a checkout of that repository:

```bash
scripts/contract-files.sh check ../tenavu-contract
```

## Verified runtimes

| Runtime | How |
|---|---|
| Mule CE 4.9.0, Java 17 | `mvn clean verify`: MUnit and the applications of `src/it`; the [execution summary](../README.md#execution-summary) on hand-written and automatic ends, with HTTP, VM and DB on H2; the fields per connector with HTTP 1.11.3, Web Service Consumer 2.1.4, DB 1.16.0 on H2 2.2, JMS 1.10.3 on ActiveMQ 5.19 (`vm://`), File 1.5.5 and SFTP 2.7.3 on Apache MINA SSHD; the business trail: the key across private flows, sub-flows, `scatter-gather`, `choice`, `try`, `foreach`, `parallel-foreach`, `until-successful`, `async`, error handlers and the scope, an HTTP and a JMS hop, no key over VM, and the two DataWeave functions; the logger of each event and a level set for one [category](../README.md#categories) |
| CloudHub 2.0, Mule 4.9.17 LTS, Java 17 | The two operations, with a throwaway application on 2026-12-03: the event as one line, a company policy from a jar, the hash key as a protected property, and a deployment stopped by an invalid policy. The scope on 2026-12-04, with the [payments example](https://github.com/tenavu/tenavu-examples) and the trace point names of that day (`BEFORE_REQUEST` and `AFTER_REQUEST` are today's `client.start` and `client.end`): 21 events of its requests, all valid against the contract's event schema |

Automatic events: verified on Mule CE 4.9.0 only, by this build (HTTP 1.11.3, VM 2.0.1, DB 1.16.0,
JMS 1.10.3, File 1.5.5 and APIkit 1.13.7). Not verified: their registration and behaviour on Mule
4.10, on 4.11 (a spike ran the registration locally, not this code) and on CloudHub 2.0 (a spike ran
the registration there, not this code); the calls of WSC, SFTP and Anypoint MQ (their operations are
in the table and its vectors, but no application ran them traced); the status of a targeted request
with another HTTP connector version; API Manager autodiscovery.

Not verified: the [debug session](../README.md#debug-one-request) on any runtime but Mule CE 4.9.0 in this build,
a level set for `tenavu.logger.debug` in Runtime Manager on CloudHub 2.0, and what a caller can turn on
with its own correlation id, client id or key (capped at 1,000 lines for each value).

Not verified: the execution summary on any other runtime (a spike read the error of a failed flow's
notification on 4.11.0 too, not this code) or CloudHub, from sources other than HTTP, and around
`parallel-foreach`, `until-successful` and APIkit.

Not verified: the business trail on any runtime but Mule CE 4.9.0 in this build (on 4.11.0 only the
function call form ran, in the SW-327 spike) and on CloudHub; the key through an APIkit router; the
key over AMQP, Anypoint MQ, IBM MQ, Kafka and batch, whose connectors or modules cannot be run here
without an enterprise licence or were not measured (SW-341). Not verified either: a level set for one
[category](../README.md#categories) on CloudHub 2.0, whether in the `log4j2.xml` or in Runtime Manager (the tests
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
([ADR 1](adr/0001-policy-on-the-classpath.md)), so check it on each new runtime version.
