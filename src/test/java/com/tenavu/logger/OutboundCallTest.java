/*
 * What a flow cannot set up for the scope: two executions that overlap with different
 * correlation ids, an error without a Mule type, attributes that cannot be read, a log that
 * fails. The chain and the callback are fakes; the copy and the event builder are real. Each
 * test is named after a scenario of the outbound-request-logging spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import com.tenavu.logger.internal.policy.DataPolicy;

import java.net.ConnectException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.runtime.api.connection.ConnectionException;
import org.mule.runtime.api.exception.DefaultMuleException;
import org.mule.runtime.api.exception.MuleException;
import org.mule.runtime.extension.api.runtime.operation.Result;
import org.mule.runtime.extension.api.runtime.process.CompletionCallback;
import org.mule.runtime.extension.api.runtime.route.Chain;

class OutboundCallTest {

  private static final DataPolicy POLICY =
      DataPolicy.load(new URLClassLoader(new URL[0], null), name -> Optional.empty());

  private final List<String> warnings = new ArrayList<>();
  private final Warnings sink = (field, rule, message) -> warnings.add(field + "|" + rule + "|" + message);

  /** The lines of one execution. */
  private static class Lines implements OutboundCall.Sink {
    private final List<String> lines = new ArrayList<>();

    @Override
    public boolean isEnabled(Severity severity) {
      return true;
    }

    @Override
    public void write(Severity severity, LogEvent.Built event) {
      lines.add(event.json());
    }

    private JsonNode event(int index) {
      return EventSchema.valid(lines.get(index));
    }
  }

  /** The end of one execution, as the flow would see it. */
  private static final class Ending implements CompletionCallback<Object, Object> {
    private Result<Object, Object> result;
    private Throwable error;
    private int calls;

    @Override
    public void success(Result<Object, Object> value) {
      result = value;
      calls++;
    }

    @Override
    public void error(Throwable value) {
      error = value;
      calls++;
    }
  }

  /** What the chain returns on success; only its identity matters. */
  private static final Result<Object, Object> RESULT = new Result<>() {
  };

  /** A chain that does what the test says before it succeeds, or fails with the given error. */
  private static Chain chain(Runnable body, Throwable failure) {
    return new Chain() {
      @Override
      @SuppressWarnings({"unchecked", "rawtypes"})
      public void process(Consumer<Result> success, BiConsumer<Throwable, Result> error) {
        body.run();
        if (failure == null) {
          success.accept(RESULT);
        } else {
          error.accept(failure, null);
        }
      }

      @Override
      @SuppressWarnings("rawtypes")
      public void process(Object payload, Object attributes, Consumer<Result> success,
          BiConsumer<Throwable, Result> error) {
        throw new UnsupportedOperationException();
      }

      @Override
      @SuppressWarnings("rawtypes")
      public void process(Result input, Consumer<Result> success, BiConsumer<Throwable, Result> error) {
        throw new UnsupportedOperationException();
      }
    };
  }

  private OutboundCall call(String correlationId, OutboundCall.Sink lines, Map<String, Object> attributes) {
    LogEvent.Context context = new LogEvent.Context("orders-api", null, "test", correlationId, "orders-flow", false);
    return new OutboundCall(new LogEvent(POLICY, sink), context, sink, lines, Severity.INFO,
        new OutboundCall.Parameters(null, null, null, attributes));
  }

  /** A chain that succeeds with that result. */
  private static Chain returning(Result<Object, Object> result) {
    return new Chain() {
      @Override
      @SuppressWarnings({"unchecked", "rawtypes"})
      public void process(Consumer<Result> success, BiConsumer<Throwable, Result> error) {
        success.accept(result);
      }

      @Override
      @SuppressWarnings("rawtypes")
      public void process(Object payload, Object attributes, Consumer<Result> success,
          BiConsumer<Throwable, Result> error) {
        throw new UnsupportedOperationException();
      }

      @Override
      @SuppressWarnings("rawtypes")
      public void process(Result input, Consumer<Result> success, BiConsumer<Throwable, Result> error) {
        throw new UnsupportedOperationException();
      }
    };
  }

  /** The last event of one execution around {@code target}, with {@code before} as the attributes before it. */
  private JsonNode end(CallFields.Target target, Object before, Chain chain) {
    Lines lines = new Lines();
    LogEvent.Context context = new LogEvent.Context("orders-api", null, "test", "correlation-1", "orders-flow", false);
    new OutboundCall(new LogEvent(POLICY, sink), context, sink, lines, Severity.INFO,
        new OutboundCall.Parameters(null, null, null, null, null, null, null, target, null, before))
        .run(chain, new Ending());
    return lines.event(lines.lines.size() - 1);
  }

  /** As {@link #end(CallFields.Target, Object, Chain)}, with {@code payloadBefore} as the payload before it. */
  private JsonNode end(CallFields.Target target, Object before, Object payloadBefore, Chain chain) {
    Lines lines = new Lines();
    LogEvent.Context context = new LogEvent.Context("orders-api", null, "test", "correlation-1", "orders-flow", false);
    new OutboundCall(new LogEvent(POLICY, sink), context, sink, lines, Severity.INFO,
        new OutboundCall.Parameters(null, null, null, null, null, new ContentReader.Source(payloadBefore, null, null),
            null, target, null, before))
        .run(chain, new Ending());
    return lines.event(lines.lines.size() - 1);
  }

  private static CallFields.Target target(String connector, String operation, AttributesRule rule, boolean several) {
    return new CallFields.Target(connector, operation, null, false, rule, several);
  }

  private static AttributesRule declared(Class<?> type) {
    return new AttributesRule(AttributesRule.Kind.CLASS, type.getName());
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void await(CountDownLatch latch) {
    try {
      assertTrue(latch.await(10, TimeUnit.SECONDS));
    } catch (InterruptedException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  @DisplayName("Concurrent executions")
  void concurrentExecutions() throws InterruptedException {
    Lines slow = new Lines();
    Lines fast = new Lines();
    CountDownLatch slowStarted = new CountDownLatch(1);
    CountDownLatch fastEnded = new CountDownLatch(1);
    OutboundCall slowCall = call("slow-1", slow, null);
    // The slow call waits before the fast one starts and after it ends: a clock shared by the
    // two would lose the first half.
    Thread thread = new Thread(() -> slowCall.run(chain(() -> {
      sleep(300);
      slowStarted.countDown();
      await(fastEnded);
      sleep(300);
    }, null), new Ending()));
    thread.start();
    await(slowStarted);
    call("fast-1", fast, null).run(chain(() -> { }, null), new Ending());
    fastEnded.countDown();
    thread.join(10_000);

    assertEquals("slow-1", slow.event(1).get("tenavu.correlation_id").asText());
    assertEquals("fast-1", fast.event(1).get("tenavu.correlation_id").asText());
    assertTrue(slow.event(1).get("tenavu.duration_ms").longValue() >= 600);
    assertTrue(fast.event(1).get("tenavu.duration_ms").longValue() < 300);
  }

  @Test
  @DisplayName("Scope")
  void scope() {
    Lines lines = new Lines();
    LogEvent.Context context = new LogEvent.Context("orders-api", null, "test", "c-1", "orders-flow", false);
    new OutboundCall(new LogEvent(POLICY, sink), context, sink, lines, Severity.INFO,
        new OutboundCall.Parameters(null, null, "Card Authorisation", null)).run(chain(() -> { }, null), new Ending());
    assertEquals("client.start", lines.event(0).get("tenavu.trace_point").asText());
    assertEquals("client.end", lines.event(1).get("tenavu.trace_point").asText());
    assertEquals("card_authorisation", lines.event(0).get("tenavu.process.stage").asText());
    assertEquals("card_authorisation", lines.event(1).get("tenavu.process.stage").asText());
  }

  @Test
  @DisplayName("Caller's fields: a map the call changes does not change the end event")
  void theCallChangesTheMap() {
    Map<String, Object> attributes = new LinkedHashMap<>(Map.of("com.acme.value", "before"));
    Lines lines = new Lines();
    call("c-1", lines, attributes).run(chain(() -> attributes.put("com.acme.value", "after"), null), new Ending());
    assertEquals("before", lines.event(0).get("com.acme.value").asText());
    assertEquals("before", lines.event(1).get("com.acme.value").asText());
  }

  @Test
  @DisplayName("Error without a Mule type")
  void errorWithoutAMuleType() {
    Lines lines = new Lines();
    Ending ending = new Ending();
    RuntimeException failure = new IllegalStateException("password=synthetic-secret");
    call("c-1", lines, null).run(chain(() -> { }, failure), ending);

    JsonNode after = lines.event(1);
    assertEquals("ERROR", after.get("severity_text").asText());
    assertEquals("client.end", after.get("tenavu.trace_point").asText());
    assertEquals("Request failed", after.get("body").asText());
    assertTrue(after.has("tenavu.duration_ms"));
    assertFalse(after.has("error.type"));
    assertFalse(lines.lines.toString().contains("synthetic-secret"));
    assertSame(failure, ending.error);
    assertEquals(1, ending.calls);
  }

  /** The type the call raised, as the runtime gives it in the error the scope gets. */
  private static MuleException typed(String namespace, String identifier, Throwable cause) {
    DefaultMuleException failure = new DefaultMuleException("the call failed", cause);
    failure.getExceptionInfo().setErrorType(Errors.of(namespace, identifier, null, null, null).getErrorType());
    return failure;
  }

  /** Checks that the flow gets one connection exception with the call's type and nothing untyped. */
  private static ConnectionException assertTyped(MuleException failure, ConnectionException deepest, Ending ending) {
    ConnectionException passed = assertInstanceOf(ConnectionException.class, ending.error);
    assertSame(failure.getExceptionInfo().getErrorType(), passed.getErrorType().orElseThrow());
    assertEquals(deepest.getMessage(), passed.getMessage());
    assertSame(deepest.getCause(), passed.getCause());
    for (Throwable cause = passed.getCause(); cause != null; cause = cause.getCause()) {
      assertFalse(cause instanceof ConnectionException, "a connection exception with no type is left in the chain");
    }
    assertEquals(1, ending.calls);
    return passed;
  }

  @Test
  @DisplayName("Failed call: a connection failure keeps the type the call raised")
  void connectionFailureKeepsItsType() {
    // The shape seen with the JMS broker down (SW-335 spike, CE 4.9.0): a connection exception
    // typed JMS:CONNECTIVITY over an untyped one, which the runtime would type as the scope's own.
    ConnectException refused = new ConnectException("Connection refused");
    ConnectionException untyped = new ConnectionException("Could not connect to broker URL: tcp://127.0.0.1:1", refused);
    untyped.addInfo("Broker", "tcp://127.0.0.1:1");
    untyped.addSuppressed(new IllegalStateException("closing"));
    MuleException failure = typed("JMS", "CONNECTIVITY",
        new ConnectionException("wrapped", new IllegalStateException(untyped),
            Errors.of("JMS", "CONNECTIVITY", null, null, null).getErrorType()));
    Lines lines = new Lines();
    Ending ending = new Ending();
    call("c-1", lines, null).run(chain(() -> { }, failure), ending);

    assertEquals("JMS:CONNECTIVITY", lines.event(1).get("error.type").asText());
    ConnectionException passed = assertTyped(failure, untyped, ending);
    assertEquals("tcp://127.0.0.1:1", passed.getInfo().get("Broker"));
    assertEquals(1, passed.getSuppressed().length);
  }

  @Test
  @DisplayName("Failed call: a type that is not a connectivity one is kept too")
  void otherTypesOverAConnectionFailureAreKept() {
    // An until-successful that gives up on a connection, or an error mapping (APP:BROKER from
    // JMS:CONNECTIVITY): the runtime would type both as TENAVU-LOGGER:CONNECTIVITY.
    for (String[] type : new String[][] {{"MULE", "RETRY_EXHAUSTED"}, {"APP", "BROKER"}}) {
      ConnectionException untyped = new ConnectionException("refused", new ConnectException("Connection refused"));
      MuleException failure = typed(type[0], type[1], untyped);
      Ending ending = new Ending();
      call("c-1", new Lines(), null).run(chain(() -> { }, failure), ending);
      assertTyped(failure, untyped, ending);
    }
  }

  @Test
  @DisplayName("Failed call: a Mule exception with no type goes on unchanged")
  void aMuleExceptionWithNoTypeGoesOnUnchanged() {
    DefaultMuleException failure = new DefaultMuleException("the call failed",
        new ConnectionException("refused", new ConnectException("Connection refused")));
    Ending ending = new Ending();
    call("c-1", new Lines(), null).run(chain(() -> { }, failure), ending);
    assertSame(failure, ending.error);
  }

  @Test
  @DisplayName("Failed call: a chain of causes too long or in a loop goes on unchanged")
  void causesTooLongOrInALoopGoOnUnchanged() {
    Throwable longChain = new ConnectionException("refused", new ConnectException("Connection refused"));
    for (int i = 0; i < 70; i++) {
      longChain = new IllegalStateException("level " + i, longChain);
    }
    MuleException deep = typed("JMS", "CONNECTIVITY", longChain);
    Ending ending = new Ending();
    call("c-1", new Lines(), null).run(chain(() -> { }, deep), ending);
    assertSame(deep, ending.error);

    IllegalStateException first = new IllegalStateException("first");
    ConnectionException second = new ConnectionException("refused", first);
    first.initCause(second);
    MuleException loop = typed("JMS", "CONNECTIVITY", second);
    Ending looped = new Ending();
    call("c-1", new Lines(), null).run(chain(() -> { }, loop), looped);
    assertSame(loop, looped.error);
  }

  @Test
  @DisplayName("Failed call: an error with no connection failure goes on unchanged")
  void otherErrorsGoOnUnchanged() {
    MuleException failure = typed("FILE", "ILLEGAL_PATH", new IllegalArgumentException("no such file"));
    Ending ending = new Ending();
    call("c-1", new Lines(), null).run(chain(() -> { }, failure), ending);
    assertSame(failure, ending.error);
  }

  @Test
  @DisplayName("Error without a Mule type: a connection failure with no type goes on unchanged")
  void untypedConnectionFailureGoesOnUnchanged() {
    ConnectionException failure = new ConnectionException("refused", new ConnectException("Connection refused"));
    Ending ending = new Ending();
    call("c-1", new Lines(), null).run(chain(() -> { }, failure), ending);
    assertSame(failure, ending.error);
  }

  @Test
  @DisplayName("Event cannot be built: attributes that cannot be read")
  void attributesThatCannotBeRead() {
    Map<String, Object> attributes = new LinkedHashMap<>() {
      private static final long serialVersionUID = 1L;

      @Override
      public Set<Map.Entry<String, Object>> entrySet() {
        throw new IllegalStateException("cannot read 4111111111111111");
      }

      @Override
      public int size() {
        return 1;
      }
    };
    Lines lines = new Lines();
    Ending ending = new Ending();
    boolean[] ran = new boolean[1];
    call("c-1", lines, attributes).run(chain(() -> ran[0] = true, null), ending);

    assertTrue(ran[0]);
    assertEquals(1, ending.calls);
    assertEquals(null, ending.error);
    assertSame(RESULT, ending.result);
    assertEquals(2, lines.lines.size());
    assertEquals("Request started", lines.event(0).get("body").asText());
    assertEquals("Request finished", lines.event(1).get("body").asText());
    assertFalse(lines.lines.toString().contains("4111111111111111"));
    assertTrue(warnings.stream().anyMatch(warning -> warning.startsWith("attributes|unreadable|")), warnings.toString());
    assertFalse(warnings.toString().contains("4111111111111111"));
  }

  @Test
  @DisplayName("Event cannot be built: one attribute value that throws when read")
  void anAttributeValueThatThrows() {
    List<Object> unreadable = new ArrayList<>() {
      private static final long serialVersionUID = 1L;

      @Override
      public java.util.Iterator<Object> iterator() {
        throw new IllegalStateException("cannot read 4111111111111111");
      }

      @Override
      public int size() {
        return 1;
      }

      @Override
      public Object get(int index) {
        throw new IllegalStateException("cannot read 4111111111111111");
      }
    };
    Lines lines = new Lines();
    Ending ending = new Ending();
    call("c-1", lines, Map.of("com.acme.items", unreadable)).run(chain(() -> { }, null), ending);

    assertSame(RESULT, ending.result);
    assertEquals(1, ending.calls);
    assertEquals(2, lines.lines.size());
    lines.event(0);
    lines.event(1);
    assertFalse(lines.lines.toString().contains("4111111111111111"));
  }

  @Test
  @DisplayName("Event cannot be built: a log that fails does not change the call")
  void aLogThatFails() {
    Lines failing = new Lines() {
      @Override
      public void write(Severity severity, LogEvent.Built event) {
        throw new NoClassDefFoundError("appender");
      }
    };
    boolean[] ran = new boolean[1];
    Ending ended = new Ending();
    call("c-1", failing, null).run(chain(() -> ran[0] = true, null), ended);
    assertTrue(ran[0]);
    assertEquals(1, ended.calls);
    assertEquals(null, ended.error);

    RuntimeException failure = new IllegalArgumentException("synthetic");
    Ending failed = new Ending();
    call("c-2", failing, null).run(chain(() -> { }, failure), failed);
    assertSame(failure, failed.error);
    assertTrue(warnings.stream().anyMatch(warning -> warning.startsWith("event|failed|")), warnings.toString());
  }

  @Test
  @DisplayName("Same attributes after the call")
  void sameAttributesAfterTheCall() {
    Attributes.Jms before = new Attributes.Jms("orders.in", "ID:1", false, 1, Map.of());
    CallFields.Target consume = target("jms", "consume", AttributesRule.IDENTITY, false);
    JsonNode stale = end(consume, before, returning(Fakes.result("x", before)));
    assertEquals("jms", stale.get("messaging.system.name").asText());
    for (String key : List.of("messaging.destination.name", "messaging.message.id", "tenavu.messaging.redelivered",
        "tenavu.messaging.delivery_count")) {
      assertFalse(stale.has(key), key);
    }
    Attributes.Jms received = new Attributes.Jms("orders.in", "ID:2", false, 1, Map.of("customerEmail", "a@b.c"));
    JsonNode fresh = end(consume, before, returning(Fakes.result("x", received)));
    assertEquals("ID:2", fresh.get("messaging.message.id").asText());
    assertFalse(fresh.toString().contains("a@b.c"));
    // No attributes before the call: the consumed message's are the call's own.
    assertEquals("ID:2", end(consume, null, returning(Fakes.result("x", received))).get("messaging.message.id").asText());
  }

  @Test
  @DisplayName("Model not readable")
  void modelNotReadable() {
    JsonNode http = end(target("http", "request", AttributesRule.HTTP_ONLY, false), null,
        returning(Fakes.result("{}", new Attributes.Response(200))));
    assertEquals(200, http.get("http.response.status_code").asInt());
    JsonNode file = end(target("file", "read", AttributesRule.HTTP_ONLY, false), null,
        returning(Fakes.result("x", new Attributes.LocalFile(12, "/in/customer-jane.txt"))));
    assertFalse(file.has("file.size"));
  }

  @Test
  @DisplayName("Attributes of another class")
  void attributesOfAnotherClass() {
    JsonNode event = end(target("file", "read", declared(Attributes.File.class), false), null,
        returning(Fakes.result("x", new Attributes.Response(200))));
    assertFalse(event.has("file.size"));
    assertFalse(event.has("http.response.status_code"));
  }

  @Test
  @DisplayName("Declared class is a superclass")
  void declaredClassIsASuperclass() {
    JsonNode event = end(target("file", "read", declared(Attributes.File.class), false), null,
        returning(Fakes.result("x", new Attributes.LocalFile(12, "/in/customer-jane.txt"))));
    assertEquals(12, event.get("file.size").asInt());
    assertFalse(event.toString().contains("customer-jane"));
  }

  @Test
  @DisplayName("Declared class is an interface")
  void declaredClassIsAnInterface() {
    JsonNode event = end(target("file", "read", declared(Attributes.FileAttributes.class), false), null,
        returning(Fakes.result("x", new Attributes.LocalFile(12, "/in/customer-jane.txt"))));
    assertEquals(12, event.get("file.size").asInt());
  }

  @Test
  @DisplayName("Write after a call: a void operation reads nothing")
  void writeAfterACall() {
    JsonNode event = end(target("file", "write", AttributesRule.NEVER, false), null,
        returning(Fakes.result("x", new Attributes.Response(200))));
    assertFalse(event.has("http.response.status_code"));
  }

  @Test
  @DisplayName("Two HTTP calls: nothing read from the result or the error")
  void severalOperations() {
    CallFields.Target several = target("http", "request", declared(Attributes.Response.class), true);
    JsonNode success = end(several, null, returning(Fakes.result("{}", new Attributes.Response(200)
        .header("Content-Length", "14"))));
    assertFalse(success.has("http.response.status_code"));
    assertFalse(success.has("http.response.body.size"));
    JsonNode failure = end(several, null, chain(() -> { },
        new IllegalStateException("x", new Fakes.FailedResponse("404", new Attributes.Response(404)))));
    assertFalse(failure.has("http.response.status_code"));
    CallFields.Target db = target("db", "update", AttributesRule.NEVER, true);
    JsonNode update = end(db, null, returning(Fakes.result(new Attributes.StatementResult(2), null)));
    assertEquals("update", update.get("db.operation.name").asText());
    assertFalse(update.has("tenavu.db.affected_rows"));
  }

  @Test
  @DisplayName("Failed HTTP call: the failed response's status, never the attributes before the call")
  void failedHttpCall() {
    CallFields.Target http = target("http", "request", declared(Attributes.Response.class), false);
    JsonNode failure = end(http, new Attributes.Response(200), chain(() -> { },
        new IllegalStateException("x", new Fakes.FailedResponse("404", new Attributes.Response(404)))));
    assertEquals("ERROR", failure.get("severity_text").asText());
    assertEquals(404, failure.get("http.response.status_code").asInt());
    JsonNode refused = end(http, new Attributes.Response(200), chain(() -> { }, new ConnectException("refused")));
    assertFalse(refused.has("http.response.status_code"));
  }

  @Test
  @DisplayName("Call with a target: the attributes and the payload before the call are an earlier call's")
  void callWithATarget() {
    Attributes.Response earlier = new Attributes.Response(200).header("Content-Length", "14");
    CallFields.Target http = target("http", "request", declared(Attributes.Response.class), false);
    JsonNode stale = end(http, earlier, returning(Fakes.result("{}", earlier)));
    assertFalse(stale.has("http.response.status_code"));
    assertFalse(stale.has("http.response.body.size"));
    JsonNode fallback = end(target("http", "request", AttributesRule.HTTP_ONLY, false), earlier,
        returning(Fakes.result("{}", earlier)));
    assertFalse(fallback.has("http.response.status_code"));
    // No attributes before the call: a class still proves them the call's own.
    assertEquals(201, end(http, null, returning(Fakes.result("{}", new Attributes.Response(201))))
        .get("http.response.status_code").asInt());

    Attributes.StatementResult rows = new Attributes.StatementResult(3);
    CallFields.Target update = target("db", "update", AttributesRule.NEVER, false);
    assertFalse(end(update, null, rows, returning(Fakes.result(rows, null))).has("tenavu.db.affected_rows"));
    assertEquals(2, end(update, null, rows, returning(Fakes.result(new Attributes.StatementResult(2), null)))
        .get("tenavu.db.affected_rows").asInt());
  }

  @Test
  @DisplayName("Call and validation: the call's status")
  void callAndValidation() {
    JsonNode event = end(target("http", "request", declared(Attributes.Response.class), false), null,
        returning(Fakes.result("{}", new Attributes.Response(200))));
    assertEquals(200, event.get("http.response.status_code").asInt());
  }

  @Test
  @DisplayName("A driver's getter that throws: that field alone is left out")
  void throwingDriverGetter() {
    java.sql.SQLException broken = new java.sql.SQLException("duplicate key", "23505", 1062) {
      private static final long serialVersionUID = 1L;

      @Override
      public String getSQLState() {
        throw new IllegalStateException("driver bug");
      }
    };
    RuntimeException failure = new IllegalStateException("x", broken);
    Ending failed = new Ending();
    Lines lines = new Lines();
    LogEvent.Context context = new LogEvent.Context("orders-api", null, "test", "correlation-1", "orders-flow", false);
    new OutboundCall(new LogEvent(POLICY, sink), context, sink, lines, Severity.INFO,
        new OutboundCall.Parameters(null, null, null, null, null, null, null,
            target("db", "insert", AttributesRule.NEVER, false), null, null))
        .run(chain(() -> { }, failure), failed);
    JsonNode event = lines.event(lines.lines.size() - 1);
    assertEquals("Request failed", event.get("body").asText());
    assertEquals("insert", event.get("db.operation.name").asText());
    assertEquals(1062, event.get("tenavu.db.vendor_code").asInt());
    assertFalse(event.has("db.response.status_code"));
    assertSame(failure, failed.error);
    assertTrue(warnings.stream().anyMatch(warning -> warning.startsWith("db.response.status_code|context|")),
        warnings.toString());
  }

  @Test
  @DisplayName("outbound-request-logging: a call that builds its body gives client.start no size of the payload")
  void buildsBody() {
    CallFields.Target request = new CallFields.Target("http", "request", null, false, AttributesRule.HTTP_ONLY, false);
    CallFields.Target insert = new CallFields.Target("db", "insert", null, false, AttributesRule.HTTP_ONLY, false);
    assertTrue(OutboundCall.buildsBody(request, Map.of(), Map.of("body", "#[{a: 1}]")));
    assertTrue(OutboundCall.buildsBody(request, Map.of(), Map.of()));
    assertFalse(OutboundCall.buildsBody(request, Map.of(), Map.of("body", "#[payload]")));
    assertFalse(OutboundCall.buildsBody(request, Map.of("payload", "#[vars.a]"), Map.of("body", "#[{a: 1}]")));
    assertFalse(OutboundCall.buildsBody(insert, Map.of(), Map.of()));
    assertFalse(OutboundCall.buildsBody(CallFields.Target.NONE, Map.of(), Map.of()));
  }

  @Test
  @DisplayName("outbound-request-logging: a call that builds its body gives client.start no tenavu.payload at DEBUG")
  void buildsBodyNoPayload() {
    for (boolean builds : new boolean[] {false, true}) {
      Lines lines = new Lines();
      LogEvent.Context context =
          new LogEvent.Context("orders-api", null, "test", "correlation-1", "orders-flow", true);
      new OutboundCall(new LogEvent(POLICY, sink), context, sink, lines, Severity.DEBUG,
          new OutboundCall.Parameters(null, null, null, null, null, new ContentReader.Source("sent", null, null),
              null, target("http", "request", AttributesRule.HTTP_ONLY, false), null, null))
          .ownBody(builds).run(returning(RESULT), new Ending());
      assertEquals(!builds, lines.event(0).has("tenavu.payload"), "ownBody " + builds);
    }
  }
}
