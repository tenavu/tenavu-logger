# tenavu-logger

A connector for Mule 4 that writes what an application does as events, one line of JSON each. It fills the
context of each event, and masks the secrets and the personal data that it knows before the line is written. It is part of
[tenavu](https://tenavu.com) and needs no other connector of the family.

**How to use it: [tenavu.com/docs/logger](https://tenavu.com/docs/logger/)**, also
[in Portuguese](https://tenavu.com/pt/docs/logger/).

Until 1.0.0 is on Maven Central (`com.tenavu:tenavu-logger-connector`), what exists is `1.0.0-SNAPSHOT`,
to try, and it can change.

## In your application

It needs Mule 4.9 or later and Java 17.
[Add it to your application](https://tenavu.com/docs/logger/install/) has the dependency, the repository of the
snapshots and the property that the deployment requires. Then the configuration, once:

```xml
<tenavu-logger:config name="Tenavu_Logger_Config" environmentName="${tenavu.environment.name}"/>
```

The `<mule>` element of that file needs the namespace:

```text
xmlns:tenavu-logger="http://tenavu.com/schema/mule/tenavu-logger"
```

And the `xsi:schemaLocation` that it already has needs this pair:

```text
http://tenavu.com/schema/mule/tenavu-logger http://tenavu.com/schema/mule/tenavu-logger/current/mule-tenavu-logger.xsd
```

And one step where something matters to you:

```xml
<tenavu-logger:log tracePoint="server.start" message="Order received"/>
```

## Change the connector

`mvn clean verify` (Java 17, Maven 3.9) runs the unit tests and the MUnit suites on Mule CE, with no
credential.

- [Architecture](docs/architecture.md): where things are, the classes, the tests, the contract and the
  decisions.
- [Limits](docs/limits.md): what it does not do and what was not verified.
- [Testing and verification](docs/testing.md): what each check proves, and the runtimes it ran on.
- [Performance](docs/performance.md): what it costs.
- [A payment, step by step](docs/example-payments.md): what each component of the example writes.
- [The contract](https://github.com/tenavu/tenavu-contract/blob/main/docs/contract.md), shared by the three
  connectors, owns the fields of an event (section 1), the masking (section 2) and what the event says of the
  answer to an error (section 3, "In the log"). A change to them starts there.
- [Specifications](openspec/specs): what the connector must do.
- [tenavu-tests](https://github.com/tenavu/tenavu-tests) runs whole applications against the connector.
- [How to contribute](https://github.com/tenavu/.github/blob/main/CONTRIBUTING.md).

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

## License

Apache License 2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE).
