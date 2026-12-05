# Tasks

## 1. Contract

- [ ] 1.1 tenavu-contract#16 merged. Verify: its `scripts/check.py` and CI on `main`.
- [ ] 1.2 Move the pin to that commit and copy `vectors/trace-points/call-fields.json` with the schemas. Verify: `scripts/contract-files.sh check <tenavu-contract>`; `SchemaIT` and `EmittedLineIT` pass against the new schema.

## 2. The attributes rule

- [ ] 2.1 `CallFields.Target` gains the operation's name and its attributes rule (`NEVER`, `CLASS` with a name, `IDENTITY`, `HTTP_ONLY`); `Wrapped.find` also counts the connector operations under the scope. `LogOperations` reads the rule from `muleContext.getExtensionManager()` with the target, once per scope, `HTTP_ONLY` on any failure, and warns once when the scope wraps more than one connector operation. "Two HTTP calls", "Call and validation", "Database then file" (Several operations): `WrappedTest` (unit, new) and `log-request-http-test-suite.xml`, `log-request-db-test-suite.xml` (MUnit); the rule from a model: `AttributesRuleTest` (unit, new, over `ExtensionModel` and `OperationModel` stubs: void, class, a type with no class, an operation under a configuration, an operation the model does not list, a lookup that throws).
- [ ] 2.2 `log-request` gains `messageAttributes` (Advanced tab, default `#[attributes]`), passed into `OutboundCall.Parameters`. "No attributes before the call": `log-request-jms-test-suite.xml` (MUnit, new). "Default messages", "Caller's fields", "Expression that fails": `log-request-test-suite.xml` (MUnit, existing, unchanged).
- [ ] 2.3 `CallFields` reads the attributes after a successful call only as the rule allows (class names walked up the superclasses, cached per class; identity against `messageAttributes`). "Read after a call", "Write after a call": `log-request-file-test-suite.xml` (MUnit, new; the second scenario moves there from `log-request-http-test-suite.xml`); "Publish after a call", "Consume after a call": `log-request-jms-test-suite.xml`; "Same attributes after the call", "Model not readable": `OutboundCallTest` (unit; the same object as `messageAttributes`, and a target with `HTTP_ONLY`); "HTTP answer": `log-request-http-test-suite.xml` (MUnit, existing).

## 3. The fields per connector

- [ ] 3.1 `CallFields` adds the fields of contract §1 per connector: `rpc.system.name` and `db.operation.name` on `client.start` and `client.end`; on success from the attributes or the result (`getStatusCode`, `getAdditionalTransportData`, `getAffectedRows` of the DB `StatementResult`, the JMS headers and JMSX properties, `getSize`); `failed` takes the error and walks its causes once, at most 64 deep (`ErrorMessageAwareException`, `SQLException`, the class named `org.mule.soap.api.exception.SoapFaultException`). Its `KEYS` gains every new field. The contract's `call` vectors: `CallVectorsTest` (unit, new, from `src/test/resources/contract/vectors/trace-points/call-fields.json`, each case's `call` turned into stub attributes, result and error; `TracePointVectorsTest` keeps `fields.json`).
- [ ] 3.2 `LogEvent.accept` types the new keys as the schema does. Verify: `LogEventTest` (unit) and `SchemaIT`.
- [ ] 3.3 Test-only dependencies in `pom.xml` for the MUnit run, each with its version in the properties: DB connector 1.16.0 and H2, JMS connector and ActiveMQ (`vm://`, no persistence), Web Service Consumer 2.1.4, SFTP connector and Apache MINA SSHD; the SOAP service is a listener of the test application with a fixed WSDL under `src/test/resources`. Verify: `mvn clean verify` on CE 4.9.0 with `~/.m2/clients/mule-opensource.xml`.
- [ ] 3.4 "Failed HTTP call", "Refused HTTP call": `log-request-http-test-suite.xml`; "SOAP call", "SOAP 1.1 fault", "SOAP 1.2 fault": `log-request-wsc-test-suite.xml`; "Database update", "Database select", "Database failure": `log-request-db-test-suite.xml`; "Message consumed", "Nothing to consume": `log-request-jms-test-suite.xml`; "File and SFTP read": `log-request-file-test-suite.xml` (all MUnit, new except HTTP).
- [ ] 3.5 "Values in a database error", "Fault reason and user property", "File name" (Never in the fields): the same suites at DEBUG, the DB one with an error handler that logs `error`, each reading every line of `tenavu.logger` and `com.tenavu.logger` for the values (`log4j2-test.xml` sends both to files).

## 4. Error point and attributes

- [ ] 4.1 `TracePointFields` leaves `exception.message`, and `exception.stacktrace` at DEBUG, out on `error` for a `DB` error or `WSC:SOAP_FAULT`. "Database error", "SOAP fault": `ErrorPointTest` (unit); "Stack trace of a database error": `DebugDetailsTest` (unit); "Request details", "Stack trace", "Stack trace at ERROR", "INFO reads nothing more": existing; the contract's `call` case on `error`: `CallVectorsTest`. "Timeout", "Secret and long description", "Unknown failing component", "No error": `ErrorPointTest` (existing).
- [ ] 4.2 `LogEvent` leaves out `db.query.text`, and `file.path`, `file.name`, `file.directory` at INFO or above, as entries the schema rejects. "Keys a call never writes": `LogEventTest` (unit); "Semantic convention attributes", "Rejected entries": existing.

## 5. Documentation and checks

- [ ] 5.1 README (the `log-request` fields per connector, `messageAttributes`, the never rules, the pinned contract commit and copied vectors, "Not verified": CE 4.10/4.11, CloudHub, EE, other databases and brokers, JMS 2.x), `docs/architecture.md` (the model lookup, the per-connector reads), `docs/performance.md` (the per-call reads, the spike's figures), new ADR 9 (the declared attributes type through internal API).
- [ ] 5.4 Open a card on SW (label `mulesoft`) to check the fields per connector on Mule 4.11 and CloudHub 2.0 before the first release, as SW-337 asks. Verify: the card's id in the pull request.
- [ ] 5.2 `mvn clean verify` (Java 17, Mule CE settings) and `openspec validate --all --strict`.
- [ ] 5.3 Code review by two independent reviewers on different models; then `openspec archive per-connector-call-fields -y` and `openspec validate --all --strict`.
