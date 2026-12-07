# Tasks

## 1. Spike

- [ ] 1.1 Build a configuration with `environmentName` and an operation that reads it; install the connector; in Studio check the list of a value provider on `level`, the example text, and that an expression is still accepted. Verified by: a note in the change with what Studio showed.
- [x] 1.2 Check whether `AutomaticRegistration` can read the element by type with no `config-ref`; record the answer in design.md (decision 3). Verified by: an integration application in `src/it` with the element and no operation (result in design.md, "Spike result").

## 2. Operations

- [ ] 2.1 Rename `log-to-target` to `log-json` in the code, the Javadoc, the MUnit suites and the `src/it` applications. Verified by: `mvn clean verify -Pintegration`.
- [ ] 2.2 Value providers for `level`, `tracePoint`, `outcomeCategory` and the scope's `level`; examples on `processStage`, `outcome`, `eventName`, `loggerCategory`, `businessKey`. Verified by: a unit test that each provider lists exactly the contract's values.
- [ ] 2.3 Move `payload`, `messageAttributes`, `error` and `status` as the spec says. Verified by: the schema test of "Public names".

## 3. Element

- [ ] 3.1 The configuration with its fields, the defaults from the properties and the load error naming the field. Verified by: unit tests of each field and of the disagreement case.
- [ ] 3.2 `Shared` and `AutomaticRegistration` read the element or the properties. Verified by: the integration applications with the element only, the properties only, and both.

## 4. Documents

- [ ] 4.1 README for the developer: fields with an example column and the line each example writes, the fields filled by themselves, scenarios, what a company configures, the dependencies table. Verified by: the examples in the README are the ones the integration tests run.
- [ ] 4.2 `docs/testing.md`, `docs/limits.md` and the architecture page take what leaves the README; the other specs and AGENTS.md follow the new name. Verified by: `openspec validate --all --strict`, and no link of the repository points at a moved heading.
- [ ] 4.3 tenavu-examples uses `log-json` and the element. Verified by: its MUnit and the collection against the Docker run.
