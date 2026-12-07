## Why

`tenavu-errors` answers a failure with an RFC 9457 problem, but `tenavu-logger` cannot receive it, so
the `error` event cannot say what the caller got, and `tenavu-errors` cannot ship
`tenavu/errors-with-logger.xml` (contract section 3, "In the log"; SW-367).

## What Changes

- `log` and `log-json` get the parameter `problem`: on `tracePoint="error"` it fills
  `tenavu.problem.*`, decides the severity from its status and adds `http.response.status_code`.
- The `error` event adds `tenavu.upstream.body` and, for a database error, the SQLSTATE and the
  vendor code instead of any message.
- In a referenced error handler, `tenavu.flow.name` is no longer the handler's name.
- A logged `error` feeds `tenavu.summary.error`, also when the handler continues.
- The end accepts `partial` also when automatic, and a `partial` with a technical part is
  `technical`: parameter `failedStatuses`, variables `tenavuOutcome` and `tenavuFailedStatuses`.
- The contract pin moves to the commit that holds the contract changes below.

What `errors-with-logger.xml` will call (public names, fixed here):

```xml
<tenavu-logger:log tracePoint="error" message="#['Error handled']"
    problem="#[vars.tenavuErrorResult.body]"
    status="#[if (vars.tenavuErrorResult.http) vars.tenavuErrorResult.status else null]"/>
```

`error` keeps its default `#[error]`. Writing once per failure, and knowing whether the flow answers
over HTTP, stay in `tenavu-errors`: its `handle` result has to say both (today it has neither; `http`
above stands for it, and it calls the logger inside a `choice` on the first handling).

## Contract changes needed first (`tenavu-contract`, its own pull request)

1. Section 1, summary: an end with no error of its own, automatic or by hand, takes the last
   `error` event the execution logged, also after a handler that continued. Today the contract says
   the summary then has no `error`.
2. Section 1, `error` trace point: a database error also carries `db.response.status_code` and
   `tenavu.db.vendor_code` (ADR-008 asks for them; the contract gives them only to `client.end`).
3. Section 1, automatic events: the connector may read an outcome `partial` and the failed statuses
   from variables of its own. Today `httpStatus` is the only variable.
4. Section 1, `tenavu.flow.name`: in a referenced error handler it is the flow of the failing
   processor, or absent. Today it is "the flow that wrote the event".
5. Section 1, size: causes dropped from `tenavu.problem.causes` are added to
   `tenavu.problem.causes_omitted`.
6. Section 3, "In the log": a composite error has no `tenavu.upstream.body`.

## Out of Scope

- `tenavu/errors-with-logger.xml` and any change in `tenavu-errors`.
- Writing once per failure inside the logger.
- The Salesforce composite with status 200 (SW-325) and `tenavu-audit` (SW-368).
- A property that turns a database message or query on.
- Any publication or release.

## Implicit requirements

- **Errors and invalid input:** a problem that cannot be read or has an invalid member leaves that
  field out with a warning; logging never fails the flow (requirements).
- **Limits:** 20 causes, 2000 code points of upstream body, 1 MiB read, the event's size (requirements).
- **Repetition and idempotency:** n/a in the logger: `tenavu-errors` writes once per failure.
- **Concurrency:** the summary's error is held per execution, under the record that already holds
  stages and calls.
- **Security:** masking and "repeats data" apply to every new field (requirements).
- **Logs and observability:** this change is the `error` event and the summary.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `trace-point-context`: the `error` fields, the flow name in a referenced handler, `partial`.
- `log-operation`: the new parameters and the size order.
- `execution-summary`: the error of a handled failure.
- `business-trail`: the category of a `partial`.
- `automatic-events`: `partial` on the automatic end.

## Impact

New public names: parameters `problem` and `failedStatuses`, variables `tenavuOutcome` and
`tenavuFailedStatuses`. Nothing is published yet.

## Questions for the approver

1. **Severity:** with a usable `problem`, its status decides (`ERROR` from 500, `WARN` below) and
   `level` is ignored, so that event cannot be written at `DEBUG` (the debug session still adds its
   line). Recommended: accept.
2. **The six contract changes above.** Recommended: yes, before the code.
3. **Variable names** `tenavuOutcome` (only `partial` is read) and `tenavuFailedStatuses`.
   Recommended: accept; they cannot change after publication.
4. **Flow name in a shared handler:** the flow where the failure happened, so a failure in a private
   flow shows the private flow, also on an end a shared handler writes. Recommended: accept; the
   listener's flow would need tracking every execution even with automatic events off.

## Documentation

`README.md` (parameters, the error handler example, `partial`), `docs/limits.md`,
`docs/architecture.md` if its error path changes; vault
`10-personal/projects/mulesoft/tenavu/` (status note) after the merge.
