# Testing and verification

How the connector is built, what each check proves and on which runtimes it was run.

## Build and tests

Java 17 and Maven 3.9. Public repositories only (Maven Central and MuleSoft's releases).

```bash
mvn clean verify
mvn clean verify -Punit
```

The first runs, in order, the JUnit tests, the MUnit suites of `src/test/munit` on Mule CE, and the
checks of the generated schema and of every line the suites wrote (`SchemaIT`, `EmittedLineIT`).
`-Punit` runs only the JUnit tests (about ten seconds). CI runs both as `unit / verify` and
`build / verify` on every pull request.

All the suites are one application, so what needs a property of its own at deployment is not tested
here. Whole-application tests, alone or with tenavu-errors, are in
[`tenavu/tenavu-tests`](https://github.com/tenavu/tenavu-tests) (`src/it/tenavu-logger`), run on
demand; they block no pull request or tag.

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
point and call vectors, and the composite response vectors) are pinned to the commit in `src/test/resources/contract/commit`, `4fd5729`
(the merge of [tenavu-contract#32](https://github.com/tenavu/tenavu-contract/pull/32)). To check the
copies, with a checkout of that repository:

```bash
scripts/contract-files.sh check ../tenavu-contract
```

## Verified runtimes

| Runtime | How |
|---|---|
| Mule CE 4.9.0, Java 17 | `mvn clean verify`: MUnit; the [execution summary](https://tenavu.com/docs/logger/the-event/#the-summary) on a hand-written end (automatic ends, with HTTP, VM and DB on H2, in `tenavu/tenavu-tests`); the fields per connector with HTTP 1.11.3, Web Service Consumer 2.1.4, DB 1.16.0 on H2 2.5, JMS 1.10.3 on ActiveMQ 5.19 (`vm://`), File 1.5.5 and SFTP 2.7.3 on Apache MINA SSHD; the business trail: the key across private flows, sub-flows, `scatter-gather`, `choice`, `try`, `foreach`, `parallel-foreach`, `until-successful`, `async`, error handlers and the scope, an HTTP and a JMS hop, no key over VM, and the two DataWeave functions; the logger of each event and a level set for one [category](https://tenavu.com/docs/logger/cloudhub/#change-the-level-of-one-kind-of-event) |
| Mule CE 4.10.5, 4.12.6 and 4.13.2, Java 17 (2026-12-08) | `mvn clean verify -Dmunit.runtimeVersion=<version> -DminMuleVersionConfig=<CONNECTOR or RUNTIME>`, both values: the connector as built for 4.9.0 (before the trace ids), all MUnit suites (the fields per connector with the versions above among them), `SchemaIT` and `EmittedLineIT` |
| Mule CE 4.11.7, Java 17 (2026-12-08) | All MUnit suites, before the trace ids, with the `minMuleVersion` 4.9.0 of the connector. `SchemaIT`, `EmittedLineIT` and a `minMuleVersion` of 4.11.7 alone were not run |
| Mule CE 4.11.7, Java 17 (2026-12-09) | All MUnit suites, `trace-context-suite.xml` included, with `minMuleVersion` 4.9.0, once with no trace export (no ids) and once with the runtime properties `mule.openTelemetry.tracer.exporter.enabled=true`, `.type=HTTP`, `.endpoint` (a local OTLP/HTTP sink) and `.sampler=always_on`, added to the MUnit system properties for the run: every event of the suite had both ids, and those of a sampled trace (flag `01`) were among the exported spans |
| CloudHub 2.0, Mule 4.9.17 LTS, Java 17 | The two operations, with a throwaway application on 2026-12-03: the event as one line, a company policy from a jar, the hash key as a protected property, and a deployment stopped by an invalid policy. The scope on 2026-12-04, with the [payments example](https://github.com/tenavu/tenavu-examples) and the trace point names of that day (`BEFORE_REQUEST` and `AFTER_REQUEST` are today's `client.start` and `client.end`): 21 events of its requests, all valid against the contract's event schema |
| CloudHub 2.0, Mule 4.9.24 LTS and 4.13.2 Edge, Java 17 (2026-12-08) | The connector at `e48f46a` in the [payments example](https://github.com/tenavu/tenavu-examples), its 14 requests: 87 and 84 events read from the application's log, all valid against the contract's event schema. On both: the trace points of the scope and the flows, the `error` event of the failed calls (WARN and ERROR), the automatic start and end of a flow the application does not log, the business key, the execution summary, and the fields per connector of HTTP, SOAP (a fault included), DB on H2 (an SQL error included), JMS publish and consume on ActiveMQ inside the application, and `file.size` of a read |
| CloudHub 2.0, Mule 4.9.24 LTS, two replicas (2026-12-09) | The same example with a [debug session](https://tenavu.com/docs/logger/debug-one-request/) on and `tenavu.logger.debug` below `DEBUG`: each replica warned and wrote no extra line. Then, in Runtime Manager (its API), `tenavu.logger.debug` set to `DEBUG` and `tenavu.logger.client` to `WARN`: CloudHub replaced both replicas, each wrote the extra lines of the followed requests (18 for 6), the calls of the categories under `tenavu.logger.client` stopped and those with a `loggerCategory` of their own stayed |
| Mule CE 4.9.0, Java 17 (2026-12-10) | The status of a failed automatic end: the [three-layer example](https://github.com/tenavu/tenavu-tests/tree/main/layers) with the connector built from `b77c2dc` (SW-387) and `tenavu-errors`, its 12 scenarios. Every failed `server.end` had a status; those of 400, 404, 409 and 422 were `business`, also the 404 raised in an APIkit implementation flow and handled with no handler on the listener flow |
| CloudHub 2.0, Mule 4.9.17 LTS, Java 17 (2026-12-13) | The business key from one application to the next, and through an APIkit router: four requests to the three APIs of the [three-layer example](https://github.com/tenavu/tenavu-tests/tree/main/layers), with the automatic events on. Every event of the three had the key of the order, also the automatic end of the flow that has the router. That end, and the automatic end of a flow with a JMS source, had the execution summary. The connector was the `1.0.0-SNAPSHOT` of that day; its commit was not recorded. The events are in [`recordings/orders.json`](https://github.com/tenavu/site/blob/main/recordings/orders.json) of `tenavu/site` |

Automatic events: verified by their own tests on Mule CE 4.9.0 only, by the applications now in `tenavu/tenavu-tests`
(HTTP 1.11.3, VM 2.0.1, DB 1.16.0, JMS 1.10.3, File 1.5.5 and APIkit 1.13.7), not by this build; on CloudHub 2.0 only
what the CloudHub rows of the table list. Not verified: their registration and behaviour on Mule
4.10 to 4.13 outside CloudHub (a spike ran the registration locally on 4.11, not this code); the calls of SFTP and Anypoint MQ (their operations are
in the table and its vectors, but no application ran them traced); the status of a targeted request
with another HTTP connector version; API Manager autodiscovery.

Not verified: the [debug session](https://tenavu.com/docs/logger/debug-one-request/) on any runtime but Mule CE 4.9.0 (`tenavu/tenavu-tests`)
and the CloudHub run of the table, and what a caller can turn on
with its own correlation id, client id or key (capped at 1,000 lines for each value).

Not verified: the execution summary of automatic ends on any other runtime than those of the table (a spike read the error of a failed flow's
notification on 4.11.0 too, not this code), from sources other than HTTP and JMS, and around
`parallel-foreach` and `until-successful`.

Without `-DminMuleVersionConfig`, MUnit runs the suites twice on a later runtime, in the same log
files, and the second run's counts fail: give the property.

Not verified: the business key through an APIkit router to an end written by hand in the flow that has the router (expected to
have none, as the caller of any referenced flow); the
key over AMQP, Anypoint MQ, IBM MQ, Kafka and batch, whose connectors or modules cannot be run here
without an enterprise licence or were not measured (SW-341). Not verified either: a level set for one
[category](https://tenavu.com/docs/logger/cloudhub/#change-the-level-of-one-kind-of-event) in a `log4j2.xml` (the tests set it on Mule CE 4.9.0 through log4j's
Configurator, and CloudHub 2.0 had it set in Runtime Manager). Also not verified:
the fields per
connector of SFTP on CloudHub, on an EE runtime other than CloudHub's two above, with other databases, brokers or JMS 2.x, and
with DB 1.16.3 or WSC 2.2.4 and later (they do not deploy on CE 4.9.0); the OpenTelemetry
export of the JSON line (Mule 4.11 and later, which no test here reads; the contract records a
measurement), reading the hash key from the Secure Configuration Properties module (the lookup order
is covered by a unit test only), any runtime not in the table, and redeploying in place in one running
runtime (CloudHub 2.0 replaces the replicas). After a
failed deployment CloudHub 2.0 kept restarting the replica and did not report it as failed
for the ten minutes watched: read the application's log for the reason. The company-jar
mechanism uses an internal runtime API
([ADR 1](adr/0001-policy-on-the-classpath.md)), so check it on each new runtime version.
