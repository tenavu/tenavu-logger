# A payment, step by step

One `POST /api/payments` through the example application, and every event it writes. The runnable
application is [`tenavu-examples`](https://github.com/tenavu/tenavu-examples); the data here is
fictitious. The events come from one run of an earlier version of it, whose flows had other names, with
the automatic events on (`tenavu.trace.flows.enabled` and `tenavu.trace.calls.enabled`).

```mermaid
sequenceDiagram
    participant C as Client
    participant P as payments-flow
    participant DB as payments-db
    participant CP as card processor
    participant Q as settlement queue
    C->>P: POST /api/payments
    Note over P: server.start
    P->>DB: insert (pending)
    P->>CP: POST /processor/authorise
    CP-->>P: approved
    Note over P: internal
    P->>DB: update (approved)
    P->>Q: publish
    Note over P: server.end with the summary
    P-->>C: 201
```

## What every event has

Written by the connector on each line, and left out of the events below:

```json
{
  "severity_text": "INFO",
  "severity_number": 9,
  "service.name": "payments-app",
  "service.version": "1.0.0-SNAPSHOT",
  "deployment.environment.name": "local",
  "tenavu.contract.version": "1.0",
  "tenavu.correlation_id": "acbac250-f21d-11f1-9a64-be89c1e4e066",
  "tenavu.api.layer": "process",
  "tenavu.business.key": "ORDER-MXD1RWMN"
}
```

The `tenavu.correlation_id` and the `tenavu.business.key` (the order id, given once at the start) tie
the events of one request together.

## 1. The request arrives

```xml
<tenavu-logger:log-json tracePoint="server.start" message="Payment received" eventName="payments.payment_received"
  processStage="PAYMENT_RECEIVED" content="#[payload]" doc:name="Log the request"
  businessKey="#[if (isEmpty(vars.orderId)) null else vars.orderId]" target="start"
  attributes="#[{'app.order.id': vars.orderId}]"/>
```

The method, route, client id and size are filled from the HTTP request. The content is masked: the card keeps its last four digits, personal data is redacted and the `cvv` is gone. `log-json` also returns the event, in `vars.start`.

```json
{
  "body": "Payment received",
  "tenavu.flow.name": "payments-flow",
  "otel.event.name": "payments.payment_received",
  "tenavu.trace_point": "server.start",
  "tenavu.process.stage": "payment_received",
  "http.request.method": "POST",
  "http.route": "/api/payments",
  "tenavu.client.id": "synthetic-client-1",
  "http.request.body.size": 385,
  "tenavu.media_type": "application/json",
  "app.order.id": "ORDER-MXD1RWMN",
  "tenavu.masked_fields": [
    "content.customerReference",
    "content.card.number",
    "content.card.cvv",
    "content.card.holderName",
    "content.customer.email",
    "content.customer.phone",
    "content.customer.postcode"
  ],
  "tenavu.content": {
    "orderId": "ORDER-MXD1RWMN",
    "amount": 25.5,
    "currency": "GBP",
    "simulate": "approved",
    "customerReference": "[REDACTED]",
    "card": {
      "number": "************1111",
      "expiry": "12/30",
      "holderName": "[REDACTED]"
    },
    "customer": {
      "email": "[REDACTED]",
      "phone": "[REDACTED]",
      "postcode": "[REDACTED]"
    }
  }
}
```

## 2. The payment is stored

```xml
<tenavu-logger:log-request eventName="payments.payment_stored" message="Payment kept as pending" peer="payments-db"
  processStage="PAYMENT_PENDING" attributes="#[{'app.order.id': vars.orderId}]" target="stored" doc:name="Around the insert">
  <db:insert config-ref="payments-db" doc:name="Keep the payment as pending">
    <db:sql><![CDATA[INSERT INTO payments (order_id, amount, currency, status) VALUES (:orderId, :amount, :currency, 'PENDING')]]></db:sql>
    <db:input-parameters>#[vars.payment]</db:input-parameters>
  </db:insert>
</tenavu-logger:log-request>
```

`log-request` writes one event before the insert and one after it, with the duration and the rows changed. The connector never writes the SQL.

```json
{
  "body": "Payment kept as pending",
  "tenavu.flow.name": "payments-flow",
  "otel.event.name": "payments.payment_stored",
  "tenavu.process.stage": "payment_pending",
  "tenavu.connector": "db",
  "server.service.name": "payments-db",
  "tenavu.component.path": "payments-flow/processors/5/processors/0",
  "code.file.path": "payments.xml",
  "code.line.number": 59,
  "db.operation.name": "insert",
  "app.order.id": "ORDER-MXD1RWMN",
  "tenavu.trace_point": "client.start",
  "tenavu.media_type": "application/json"
}
```

```json
{
  "body": "Payment kept as pending",
  "tenavu.flow.name": "payments-flow",
  "otel.event.name": "payments.payment_stored",
  "tenavu.process.stage": "payment_pending",
  "tenavu.connector": "db",
  "server.service.name": "payments-db",
  "tenavu.component.path": "payments-flow/processors/5/processors/0",
  "code.file.path": "payments.xml",
  "code.line.number": 59,
  "db.operation.name": "insert",
  "app.order.id": "ORDER-MXD1RWMN",
  "tenavu.trace_point": "client.end",
  "tenavu.duration_ms": 3,
  "tenavu.db.affected_rows": 1
}
```

## 3. The card is authorised

```xml
<tenavu-logger:log-request eventName="payments.card_authorisation" message="Card authorisation" peer="card-processor"
  processStage="CARD_AUTHORISATION" attributes="#[{'http.request.method': 'POST', 'app.order.id': vars.orderId}]"
  target="authorisation" doc:name="Around the processor call">
  <http:request method="POST" config-ref="card-processor" path="/processor/authorise" doc:name="Call the card processor">
    <http:body>#[output application/json --- {amount: payload.amount, currency: payload.currency, card: payload.card}]</http:body>
    <http:headers>#[TenavuLogger::businessHeaders(vars.start.'tenavu.business.key')]</http:headers>
    <http:query-params>#[{scenario: vars.scenario}]</http:query-params>
  </http:request>
</tenavu-logger:log-request>
```

This call builds its own body (`<http:body>`), so the start has no size or media type: the connector does not guess them from the payload. Set `payload` on the scope to what you send to have them.

```json
{
  "body": "Card authorisation",
  "tenavu.flow.name": "payments-flow",
  "otel.event.name": "payments.card_authorisation",
  "tenavu.process.stage": "card_authorisation",
  "tenavu.connector": "http",
  "server.service.name": "card-processor",
  "tenavu.component.path": "payments-flow/processors/6/processors/0",
  "code.file.path": "payments.xml",
  "code.line.number": 68,
  "http.request.method": "POST",
  "app.order.id": "ORDER-MXD1RWMN",
  "tenavu.trace_point": "client.start"
}
```

## The processor (a flow with no logging component)

The mock of the processor is a flow inside the same application with nothing of the connector in it: these two are automatic events. It has the same correlation id and business key, which came with the HTTP headers.

```json
{
  "body": "Flow started",
  "tenavu.flow.name": "card-processor-mock-flow",
  "tenavu.trace_point": "server.start",
  "http.request.method": "POST",
  "http.route": "/processor/authorise",
  "http.request.body.size": 166,
  "tenavu.media_type": "application/json"
}
```

```json
{
  "body": "Flow finished",
  "tenavu.flow.name": "card-processor-mock-flow",
  "tenavu.trace_point": "server.end",
  "tenavu.duration_ms": 1,
  "tenavu.media_type": "application/json",
  "tenavu.outcome": "success"
}
```

## The answer of the processor

The end of the scope of step 3, with the status and the time the call took.

```json
{
  "body": "Card authorisation",
  "tenavu.flow.name": "payments-flow",
  "otel.event.name": "payments.card_authorisation",
  "tenavu.process.stage": "card_authorisation",
  "tenavu.connector": "http",
  "server.service.name": "card-processor",
  "tenavu.component.path": "payments-flow/processors/6/processors/0",
  "code.file.path": "payments.xml",
  "code.line.number": 68,
  "http.request.method": "POST",
  "app.order.id": "ORDER-MXD1RWMN",
  "tenavu.trace_point": "client.end",
  "tenavu.duration_ms": 8,
  "http.response.status_code": 200
}
```

## 4. A business milestone

```xml
<tenavu-logger:log tracePoint="internal" message="Card authorised" eventName="payments.card_authorised"
  processStage="CARD_AUTHORISED" content="#[vars.authorisation]" attributes="#[{'app.order.id': vars.orderId}]" doc:name="Log the authorisation"/>
```

A `log` of your own, for a step that matters to the business.

```json
{
  "body": "Card authorised",
  "tenavu.flow.name": "payments-flow",
  "otel.event.name": "payments.card_authorised",
  "tenavu.trace_point": "internal",
  "tenavu.process.stage": "card_authorised",
  "app.order.id": "ORDER-MXD1RWMN",
  "tenavu.content": {
    "status": "APPROVED",
    "authorisationCode": "A1B2C3"
  }
}
```

## 5. A call with no component around it

```xml
<db:update config-ref="payments-db" target="approved" doc:name="Mark it approved">
  <db:sql><![CDATA[UPDATE payments SET status = 'APPROVED' WHERE order_id = :orderId]]></db:sql>
  <db:input-parameters>#[{orderId: vars.orderId}]</db:input-parameters>
</db:update>
```

Automatic events again: a generic text, no business stage and none of your attributes.

```json
{
  "body": "Request started",
  "tenavu.flow.name": "payments-flow",
  "tenavu.connector": "db",
  "server.service.name": "payments-db",
  "tenavu.component.path": "payments-flow/processors/8",
  "code.file.path": "payments.xml",
  "code.line.number": 81,
  "db.operation.name": "update",
  "tenavu.trace_point": "client.start"
}
```

```json
{
  "body": "Request finished",
  "tenavu.flow.name": "payments-flow",
  "tenavu.connector": "db",
  "server.service.name": "payments-db",
  "tenavu.component.path": "payments-flow/processors/8",
  "code.file.path": "payments.xml",
  "code.line.number": 81,
  "db.operation.name": "update",
  "tenavu.trace_point": "client.end",
  "tenavu.duration_ms": 1
}
```

## 6. The settlement is queued

```xml
<tenavu-logger:log-request eventName="payments.settlement_queued" message="Payment queued for settlement" peer="settlement"
  processStage="SETTLEMENT_QUEUED" attributes="#[{'app.order.id': vars.orderId}]" doc:name="Around the publish">
  <jms:publish config-ref="settlement-queue" destination="${settlement.queue}" doc:name="Queue it for settlement">
    <jms:message>
      <jms:body>#[output application/json --- vars.payment]</jms:body>
    </jms:message>
  </jms:publish>
</tenavu-logger:log-request>
```

A publish waits for no answer, so it is one event.

```json
{
  "body": "Payment queued for settlement",
  "tenavu.flow.name": "payments-flow",
  "otel.event.name": "payments.settlement_queued",
  "tenavu.trace_point": "producer.send",
  "tenavu.process.stage": "settlement_queued",
  "tenavu.duration_ms": 1,
  "tenavu.connector": "jms",
  "server.service.name": "settlement",
  "tenavu.component.path": "payments-flow/processors/9/processors/0",
  "code.file.path": "payments.xml",
  "code.line.number": 87,
  "messaging.system.name": "jms",
  "app.order.id": "ORDER-MXD1RWMN"
}
```

## 7. The answer

```xml
<tenavu-logger:log tracePoint="server.end" message="Payment approved" eventName="payments.payment_finished"
  processStage="PAYMENT_COMPLETED" attributes="#[{'app.order.id': vars.orderId}]" doc:name="Log the answer"/>
```

The end has the status, the total time, the outcome and the summary: the stages and calls of the whole request. This one event already tells what happened.

```json
{
  "body": "Payment approved",
  "tenavu.flow.name": "payments-flow",
  "otel.event.name": "payments.payment_finished",
  "tenavu.trace_point": "server.end",
  "tenavu.process.stage": "payment_completed",
  "http.response.status_code": 201,
  "tenavu.duration_ms": 32,
  "tenavu.media_type": "application/json",
  "app.order.id": "ORDER-MXD1RWMN",
  "tenavu.summary": {
    "stages": [
      "payment_received",
      "payment_pending",
      "card_authorisation",
      "card_authorised",
      "settlement_queued"
    ],
    "calls": [
      {
        "tenavu.connector": "db",
        "server.service.name": "payments-db",
        "tenavu.component.path": "payments-flow/processors/5/processors/0",
        "code.file.path": "payments.xml",
        "code.line.number": 59,
        "tenavu.duration_ms": 3
      },
      {
        "tenavu.connector": "http",
        "server.service.name": "card-processor",
        "http.response.status_code": 200,
        "tenavu.component.path": "payments-flow/processors/6/processors/0",
        "code.file.path": "payments.xml",
        "code.line.number": 68,
        "tenavu.duration_ms": 8
      },
      {
        "tenavu.connector": "db",
        "server.service.name": "payments-db",
        "tenavu.component.path": "payments-flow/processors/8",
        "code.file.path": "payments.xml",
        "code.line.number": 81,
        "tenavu.duration_ms": 1
      },
      {
        "tenavu.connector": "jms",
        "server.service.name": "settlement",
        "tenavu.component.path": "payments-flow/processors/9/processors/0",
        "code.file.path": "payments.xml",
        "code.line.number": 87,
        "tenavu.duration_ms": 1
      }
    ]
  },
  "tenavu.outcome": "success"
}
```
