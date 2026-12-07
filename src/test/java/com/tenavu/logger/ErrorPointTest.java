/*
 * The error trace point, from a fake org.mule.runtime.api.message.Error. Each test is named
 * after a scenario of the trace-point-context spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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
}
