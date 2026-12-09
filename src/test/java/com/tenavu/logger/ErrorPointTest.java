/*
 * The error trace point, from a fake org.mule.runtime.api.message.Error. Each test is named
 * after a scenario of the trace-point-context spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.runtime.api.component.TypedComponentIdentifier;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.component.location.LocationPart;

class ErrorPointTest {

  private static final String TOKEN = "Bearer abcdefghijklmnopqrstuvwxyz0123456789";
  private final List<String> asked = new ArrayList<>();

  private Trace error(String description, String failing, Severity severity) {
    Trace trace = new Trace("error").at(severity);
    trace.error = Errors.of("HTTP", "TIMEOUT", description, failing, Errors.cause());
    trace.places = path -> {
      asked.add(path);
      return path.equals("payments-flow/processors/1")
          ? new TracePointFields.Place("payments.xml", 25, "payments-flow/processors/1") : null;
    };
    return trace;
  }

  @Test
  @DisplayName("Timeout: type, description and location")
  void timeout() {
    JsonNode event = error("Timeout exceeded", "payments-flow/processors/1 @ app:payments.xml:25",
        Severity.ERROR).run();
    assertEquals("HTTP:TIMEOUT", event.get("error.type").asText());
    assertEquals("Timeout exceeded", event.get("exception.message").asText());
    assertEquals("payments.xml", event.get("code.file.path").asText());
    assertEquals(25, event.get("code.line.number").asInt());
    assertEquals("payments-flow/processors/1", event.get("tenavu.component.path").asText());
    assertEquals(List.of("payments-flow/processors/1"), asked);
  }

  @Test
  @DisplayName("A failing component with no ` @ ` is the path whole")
  void noSeparator() {
    JsonNode event = error("x", "payments-flow/processors/1", Severity.ERROR).run();
    assertEquals(25, event.get("code.line.number").asInt());
  }

  @Test
  @DisplayName("Secret and long description")
  void secretAndLongDescription() {
    Trace secret = error("call failed with " + TOKEN, null, Severity.ERROR);
    JsonNode event = secret.run();
    assertFalse(secret.line.contains(TOKEN));
    assertTrue(event.get("tenavu.masked_fields").toString().contains("exception.message"));

    Trace longer = error("é😀".repeat(1000), null, Severity.ERROR);
    String message = longer.run().get("exception.message").asText();
    assertEquals(503, message.codePointCount(0, message.length()));
    assertTrue(message.endsWith("..."));
  }

  @Test
  @DisplayName("No error")
  void noError() {
    Trace trace = new Trace("error");
    JsonNode event = trace.run();
    for (String key : List.of("error.type", "exception.message", "code.file.path", "code.line.number",
        "tenavu.component.path", "exception.stacktrace")) {
      assertFalse(event.has(key), key);
    }
    assertTrue(trace.warnings.isEmpty());
  }

  @Test
  @DisplayName("Stack trace")
  void stackTrace() {
    Trace trace = error("x", null, Severity.DEBUG);
    JsonNode event = trace.run();
    assertTrue(event.get("exception.stacktrace").asText().contains("IllegalStateException"));
  }

  @Test
  @DisplayName("Stack trace at ERROR")
  void stackTraceAtError() {
    Trace trace = new Trace("error").at(Severity.ERROR);
    // A cause that fails when its stack trace is built: at ERROR it never is.
    trace.error = Errors.of("HTTP", "TIMEOUT", "x", null, new Throwable() {
      private static final long serialVersionUID = 1L;

      @Override
      public void printStackTrace(java.io.PrintWriter writer) {
        throw new AssertionError("a stack trace was built at ERROR");
      }
    });
    assertFalse(trace.run().has("exception.stacktrace"));
    assertTrue(trace.warnings.isEmpty(), trace.warnings.toString());
  }

  private Trace typed(String namespace, String identifier, Severity severity) {
    Trace trace = new Trace("error").at(severity);
    trace.error = Errors.of(namespace, identifier, "row 42 of customers: ana@example.com",
        "payments-flow/processors/1 @ app:payments.xml:25", Errors.cause());
    trace.places = path -> new TracePointFields.Place("payments.xml", 25, path);
    return trace;
  }

  @Test
  @DisplayName("Database error")
  void databaseError() {
    for (String identifier : List.of("QUERY_EXECUTION", "CONNECTIVITY", "BAD_SQL_SYNTAX")) {
      Trace trace = typed("DB", identifier, Severity.ERROR);
      JsonNode event = trace.run();
      assertEquals("DB:" + identifier, event.get("error.type").asText());
      assertEquals(25, event.get("code.line.number").asInt());
      assertFalse(event.has("exception.message"), identifier);
      assertFalse(trace.line.contains("ana@example.com"), trace.line);
    }
  }

  @Test
  @DisplayName("SOAP fault")
  void soapFault() {
    Trace trace = typed("WSC", "SOAP_FAULT", Severity.ERROR);
    JsonNode event = trace.run();
    assertEquals("WSC:SOAP_FAULT", event.get("error.type").asText());
    assertFalse(event.has("exception.message"));
    // Another WSC error keeps its description: only the fault repeats data.
    assertTrue(typed("WSC", "TIMEOUT", Severity.ERROR).run().has("exception.message"));
  }

  @Test
  @DisplayName("Stack trace of a database error")
  void stackTraceOfDatabaseError() {
    Trace trace = typed("DB", "QUERY_EXECUTION", Severity.DEBUG);
    JsonNode event = trace.run();
    assertFalse(event.has("exception.stacktrace"));
    assertFalse(event.has("exception.message"));
    assertFalse(trace.line.contains("ana@example.com"), trace.line);
  }

  @Test
  @DisplayName("Stack trace of a SOAP fault")
  void stackTraceOfSoapFault() {
    Trace trace = typed("WSC", "SOAP_FAULT", Severity.DEBUG);
    JsonNode event = trace.run();
    assertFalse(event.has("exception.stacktrace"));
    assertTrue(typed("WSC", "TIMEOUT", Severity.DEBUG).run().has("exception.stacktrace"));
  }

  @Test
  @DisplayName("Composite error that holds a database error or a SOAP fault")
  void compositeError() {
    String leak = "Unique index violation: VALUES ( 42, 'Jane Doe' )";
    org.mule.runtime.api.message.Error db = Errors.of("DB", "QUERY_EXECUTION", leak, null, Errors.cause());
    org.mule.runtime.api.message.Error fault = Errors.of("WSC", "SOAP_FAULT", leak, null, Errors.cause());
    org.mule.runtime.api.message.Error http = Errors.of("HTTP", "NOT_FOUND", "not found", null, Errors.cause());
    // The scatter-gather and the parallel foreach raise the same type; the fault sits two levels down.
    List<org.mule.runtime.api.message.Error> nested = List.of(http,
        Errors.of("MULE", "COMPOSITE_ROUTING", leak, null, null, List.of(fault)));
    for (List<org.mule.runtime.api.message.Error> children : List.of(List.of(db), List.of(http, db), nested)) {
      Trace trace = new Trace("error").at(Severity.DEBUG);
      trace.error = Errors.of("MULE", "COMPOSITE_ROUTING", "Exception(s) were found for route(s): 0: " + leak, null,
          Errors.cause(), children);
      JsonNode event = trace.run();
      assertEquals("MULE:COMPOSITE_ROUTING", event.get("error.type").asText());
      assertFalse(event.has("exception.message"), children.toString());
      assertFalse(event.has("exception.stacktrace"), children.toString());
      assertFalse(trace.line.contains("Jane Doe"), trace.line);
    }
    // Children that repeat no data: the description and the stack trace stay.
    Trace trace = new Trace("error").at(Severity.DEBUG);
    trace.error = Errors.of("MULE", "COMPOSITE_ROUTING", "Exception(s) were found for route(s): 0: not found", null,
        Errors.cause(), List.of(http, http));
    JsonNode event = trace.run();
    assertTrue(event.has("exception.message"));
    assertTrue(event.has("exception.stacktrace"));
  }

  @Test
  @DisplayName("Composite error nested past the depth limit, and one that shares its children")
  void compositeErrorLimits() {
    org.mule.runtime.api.message.Error chain =
        Errors.of("HTTP", "NOT_FOUND", "not found", null, Errors.cause());
    // 40 levels of composite errors over a child that repeats no data: past 32 it cannot tell.
    for (int i = 0; i < 40; i++) {
      chain = Errors.of("MULE", "COMPOSITE_ROUTING", "route " + i, null, Errors.cause(), List.of(chain));
    }
    Trace trace = new Trace("error").at(Severity.DEBUG);
    trace.error = chain;
    JsonNode event = trace.run();
    assertFalse(event.has("exception.message"));
    assertFalse(event.has("exception.stacktrace"));
    // 40 levels that each list the next one twice: every error is looked at once, so it ends.
    org.mule.runtime.api.message.Error shared = Errors.of("HTTP", "NOT_FOUND", "not found", null, null);
    for (int i = 0; i < 20; i++) {
      shared = Errors.of("MULE", "COMPOSITE_ROUTING", "route " + i, null, null, List.of(shared, shared));
    }
    org.mule.runtime.api.message.Error top = shared;
    assertTrue(org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(5),
        () -> !TracePointFields.repeatsData(top, (field, rule, message) -> { })));
  }

  @Test
  @DisplayName("Database error under another type")
  void databaseErrorUnderAnotherType() {
    String leak = "Table not found: SELECT id FROM missing WHERE email = 'ana@example.com'";
    Throwable sql = new java.sql.SQLException(leak);
    Throwable wrapped = new IllegalStateException("wrapped", sql);
    Throwable aside = Errors.cause();
    aside.addSuppressed(wrapped);
    Throwable endless = Errors.cause();
    for (int i = 0; i < 100; i++) {
      endless = new IllegalStateException("level " + i, endless);
    }
    org.mule.runtime.api.message.Error db = Errors.of("DB", "BAD_SQL_SYNTAX", leak, null, Errors.cause());
    org.mule.runtime.api.message.Error mapped = Errors.of("APP", "LOOKUP", leak, null, wrapped);
    for (org.mule.runtime.api.message.Error error : List.of(mapped,
        Errors.of("APP", "LOOKUP", leak, null, aside),
        Errors.of("APP", "LOOKUP", leak, null, endless),
        Errors.suppressing(Errors.of("MULE", "RETRY_EXHAUSTED", leak, null, Errors.cause()), List.of(db)),
        Errors.of("MULE", "COMPOSITE_ROUTING", leak, null, Errors.cause(), List.of(mapped)))) {
      Trace trace = new Trace("error").at(Severity.DEBUG);
      trace.error = error;
      JsonNode event = trace.run();
      assertTrue(event.has("error.type"));
      assertFalse(event.has("exception.message"), trace.line);
      assertFalse(event.has("exception.stacktrace"), trace.line);
      assertFalse(trace.line.contains("ana@example.com"), trace.line);
    }
    // Suppressed errors that cannot be read: the message stays out, and a warning says why.
    Trace unread = new Trace("error");
    unread.error = Errors.suppressing(Errors.of("MULE", "RETRY_EXHAUSTED", leak, null, Errors.cause()), null);
    assertFalse(unread.run().has("exception.message"));
    assertFalse(unread.warnings.isEmpty());
    // A retry that gave up on another error keeps its description and its stack trace.
    Trace trace = new Trace("error").at(Severity.DEBUG);
    trace.error = Errors.suppressing(Errors.of("MULE", "RETRY_EXHAUSTED", "not found", null, Errors.cause()),
        List.of(Errors.of("HTTP", "NOT_FOUND", "not found", null, Errors.cause())));
    JsonNode event = trace.run();
    assertTrue(event.has("exception.message"));
    assertTrue(event.has("exception.stacktrace"));
  }

  @Test
  @DisplayName("Unknown failing component")
  void unknownFailingComponent() {
    for (String failing : new String[] {null, "", " @ x", "other-flow/processors/9 @ app:x.xml:1", "@@"}) {
      Trace trace = error("Timeout", failing, Severity.ERROR);
      JsonNode event = trace.run();
      assertEquals("HTTP:TIMEOUT", event.get("error.type").asText());
      assertEquals("Timeout", event.get("exception.message").asText());
      for (String key : List.of("tenavu.component.path", "code.file.path", "code.line.number")) {
        assertFalse(event.has(key), failing + " " + key);
      }
      assertTrue(trace.warnings.isEmpty(), trace.warnings.toString());
    }
  }

  @Test
  @DisplayName("An error that is not a Mule Error leaves the fields out")
  void notAnError() {
    Trace trace = new Trace("error");
    trace.error = "just a string";
    assertFalse(trace.run().has("error.type"));
  }

  private static final String PROBLEM = "{\"type\":\"urn:tenavu:problem:upstream\",\"status\":502}";

  private static JsonNode withProblem(org.mule.runtime.api.message.Error error, Trace trace) {
    trace.error = error;
    trace.problem = new ContentReader.Source(PROBLEM, "application/java", java.nio.charset.StandardCharsets.UTF_8);
    return trace.run();
  }

  private static org.mule.runtime.api.message.Error http(Object body, String mediaType) {
    return Errors.answered(Errors.of("HTTP", "INTERNAL_SERVER_ERROR", "500", null, null), body, mediaType);
  }

  @Test
  @DisplayName("JSON error body")
  void jsonErrorBody() {
    Trace trace = new Trace("error");
    byte[] body = "{\"password\":\"s3cret\",\"reason\":\"down\"}".getBytes();
    JsonNode event = withProblem(http(body, "application/json"), trace);
    assertEquals("{\"reason\":\"down\"}", event.get("tenavu.upstream.body").asText());
    assertTrue(event.get("tenavu.masked_fields").toString().contains("\"tenavu.upstream.body\""));
    assertFalse(trace.line.contains("s3cret"));
    // text/json is JSON as well.
    Trace typed = new Trace("error");
    event = withProblem(http(body, "text/json"), typed);
    assertEquals("{\"reason\":\"down\"}", event.get("tenavu.upstream.body").asText());
    assertFalse(typed.line.contains("s3cret"));
    // Other text is masked as a value outside content and payload.
    Trace plain = new Trace("error");
    event = withProblem(http("call failed with " + TOKEN, "text/plain"), plain);
    assertFalse(plain.line.contains(TOKEN));
    assertTrue(event.get("tenavu.masked_fields").toString().contains("\"tenavu.upstream.body\""));
  }

  @Test
  @DisplayName("Long, binary and absent")
  void longBinaryAndAbsent() {
    String body = withProblem(http("x".repeat(5000), "text/xml"), new Trace("error"))
        .get("tenavu.upstream.body").asText();
    assertEquals("x".repeat(2000) + "...", body);
    assertFalse(withProblem(http("abc", "application/octet-stream"), new Trace("error")).has("tenavu.upstream.body"));
    assertFalse(withProblem(Errors.of("HTTP", "TIMEOUT", "x", null, null), new Trace("error"))
        .has("tenavu.upstream.body"));
    Trace large = new Trace("error");
    assertFalse(withProblem(http("x".repeat(ContentReader.MAX_INPUT_BYTES + 1), "text/plain"), large)
        .has("tenavu.upstream.body"));
    assertFalse(large.warnings.isEmpty());
    // Without a problem there is none.
    Trace none = new Trace("error");
    none.error = http("down", "text/plain");
    assertFalse(none.run().has("tenavu.upstream.body"));
  }

  @Test
  @DisplayName("Retried")
  void retried() {
    JsonNode event = withProblem(Errors.suppressing(
        Errors.of("MULE", "RETRY_EXHAUSTED", "gave up", null, null), List.of(http("busy", "text/plain"))),
        new Trace("error"));
    assertEquals("busy", event.get("tenavu.upstream.body").asText());
  }

  @Test
  @DisplayName("Database or SOAP")
  void databaseOrSoap() {
    org.mule.runtime.api.message.Error answered = http("row 42", "text/plain");
    org.mule.runtime.api.message.Error db = Errors.of("DB", "QUERY_EXECUTION", "x", null, null);
    for (List<org.mule.runtime.api.message.Error> routes : List.of(List.of(answered, db), List.of(answered, answered))) {
      assertFalse(withProblem(Errors.of("MULE", "COMPOSITE_ROUTING", "x", null, null, routes), new Trace("error"))
          .has("tenavu.upstream.body"));
    }
    // A composite has none, whatever its own message says.
    assertFalse(withProblem(Errors.answered(
        Errors.of("MULE", "COMPOSITE_ROUTING", "x", null, null, List.of(answered)), "row 42", "text/plain"),
        new Trace("error")).has("tenavu.upstream.body"));
    // A SOAP fault or a database error with a response of its own: it repeats data.
    for (String[] type : new String[][] {{"WSC", "SOAP_FAULT"}, {"DB", "QUERY_EXECUTION"}}) {
      assertFalse(withProblem(Errors.answered(Errors.of(type[0], type[1], "x", null, null), "row 42", "text/plain"),
          new Trace("error")).has("tenavu.upstream.body"));
    }
  }

  private static Throwable duplicate(String state, int code) {
    return new IllegalStateException("wrapped",
        new java.sql.SQLException("Duplicate key: VALUES (42, 'Jane Doe')", state, code));
  }

  @Test
  @DisplayName("Duplicate key after retries")
  void duplicateKeyAfterRetries() {
    org.mule.runtime.api.message.Error db =
        Errors.of("DB", "QUERY_EXECUTION", "Jane Doe", null, duplicate("23505", 23505));
    Trace trace = new Trace("error");
    trace.error = Errors.suppressing(Errors.of("MULE", "RETRY_EXHAUSTED", "Jane Doe", null, Errors.cause()),
        List.of(db));
    JsonNode event = trace.run();
    assertEquals("23505", event.get("db.response.status_code").asText());
    assertEquals(23505, event.get("tenavu.db.vendor_code").asInt());
    assertFalse(trace.line.contains("Jane Doe"), trace.line);
  }

  @Test
  @DisplayName("Database route of a composite")
  void databaseRouteOfAComposite() {
    Trace trace = new Trace("error");
    trace.error = Errors.of("MULE", "COMPOSITE_ROUTING", "x", null, null, List.of(
        Errors.of("HTTP", "NOT_FOUND", "x", null, Errors.cause()),
        Errors.of("DB", "QUERY_EXECUTION", "x", null, duplicate("42S02", 0))));
    JsonNode event = trace.run();
    assertEquals("42S02", event.get("db.response.status_code").asText());
    assertFalse(event.has("tenavu.db.vendor_code"));
  }

  @Test
  @DisplayName("No SQLException")
  void noSqlException() {
    Trace trace = new Trace("error");
    trace.error = Errors.of("DB", "BAD_SQL_SYNTAX", "x", null, Errors.cause());
    JsonNode event = trace.run();
    assertFalse(event.has("db.response.status_code"));
    assertFalse(event.has("tenavu.db.vendor_code"));
  }

  /** A component whose root container is a global error handler. */
  private static ComponentLocation inHandler() {
    LocationPart root = Fakes.proxy(LocationPart.class, java.util.Map.of("getPartIdentifier",
        java.util.Optional.of(Fakes.proxy(TypedComponentIdentifier.class,
            java.util.Map.of("getType", TypedComponentIdentifier.ComponentType.ERROR_HANDLER)))));
    return Fakes.proxy(ComponentLocation.class,
        java.util.Map.of("getParts", List.of(root), "getRootContainerName", "default-handler"));
  }

  @Test
  @DisplayName("Unknown component")
  void unknownComponent() {
    java.util.function.Predicate<String> flows = "post-orders"::equals;
    assertEquals("post-orders", HandlerFlow.name(inHandler(),
        () -> Errors.of("APP", "X", "x", "post-orders/processors/0 @ app:x.xml:1", null), flows));
    for (String failing : new String[] {null, "", "default-handler/0/processors/0 @ app:x.xml:1"}) {
      assertNull(HandlerFlow.name(inHandler(), () -> Errors.of("APP", "X", "x", failing, null), flows), failing);
    }
    assertNull(HandlerFlow.name(inHandler(), () -> null, flows));
  }
}
