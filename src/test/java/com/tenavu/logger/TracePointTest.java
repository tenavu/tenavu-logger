/*
 * The fields each trace point fills by itself. Each test is named after a scenario of the
 * trace-point-context spec; every event is checked against the pinned schema.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.OptionalLong;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TracePointTest {

  private static Trace request() {
    Trace trace = new Trace("server.start").held(412, "application/json; charset=UTF-8");
    trace.messageAttributes = new Attributes.Http("POST", "/api/payments", null).header("client_id", "abc");
    return trace;
  }

  private static Trace end(Object status, boolean error) {
    Trace trace = new Trace("server.end");
    trace.status = status;
    trace.error = error ? Errors.of("APP", "FAILED", "synthetic", null, null) : null;
    return trace;
  }

  private static String outcome(Trace trace) {
    return trace.run().get("tenavu.outcome").asText();
  }

  @Test
  @DisplayName("HTTP request")
  void httpRequest() {
    JsonNode event = request().run();
    assertEquals("POST", event.get("http.request.method").asText());
    assertEquals("/api/payments", event.get("http.route").asText());
    assertEquals("abc", event.get("tenavu.client.id").asText());
    assertEquals(412, event.get("http.request.body.size").asInt());
    assertEquals("application/json", event.get("tenavu.media_type").asText());
    assertFalse(event.has("http.request.header.accept"));
    assertFalse(event.has("url.query"));
  }

  @Test
  @DisplayName("Nothing to take")
  void nothingToTake() {
    Trace trace = new Trace("server.start");
    trace.messageAttributes = new Attributes.Http("GET", "/x", null);
    JsonNode event = trace.run();
    assertFalse(event.has("tenavu.client.id"));
    assertFalse(event.has("http.request.body.size"));
  }

  @Test
  @DisplayName("Content-Length stands for an unknown byte length")
  void contentLength() {
    Trace trace = new Trace("server.start");
    trace.messageAttributes = new Attributes.Http("GET", "/x", null).header("Content-Length", "412");
    assertEquals(412, trace.run().get("http.request.body.size").asInt());
  }

  @Test
  @DisplayName("Unknown media type")
  void unknownMediaType() {
    Trace trace = request().held(3, "*/*");
    assertFalse(trace.run().has("tenavu.media_type"));
  }

  @Test
  @DisplayName("Caller sends a status")
  void callerSendsAStatus() {
    Trace trace = end(200, false);
    trace.attributes = Map.of("http.response.status_code", 500);
    JsonNode event = trace.run();
    assertEquals(200, event.get("http.response.status_code").asInt());
    assertEquals(1, trace.warnings.size());
    assertTrue(trace.warnings.get(0).startsWith("attributes|filled|"), trace.warnings.get(0));
  }

  @Test
  @DisplayName("Internal step")
  void internalStep() {
    Trace trace = new Trace("internal");
    trace.messageAttributes = new Attributes.Http("GET", "/x", null).header("client_id", "abc");
    trace.status = 200;
    trace.duration = 5L;
    trace.error = Errors.of("APP", "FAILED", "synthetic", null, null);
    JsonNode event = trace.run();
    event.fieldNames().forEachRemaining(name -> {
      assertFalse(name.startsWith("http."), name);
      assertFalse(name.equals("tenavu.client.id") || name.equals("tenavu.duration_ms")
          || name.equals("tenavu.outcome") || name.equals("error.type"), name);
    });
  }

  @Test
  @DisplayName("Created")
  void created() {
    Trace trace = end(201, false);
    JsonNode event = trace.run();
    assertEquals(201, event.get("http.response.status_code").asInt());
    assertEquals("success", event.get("tenavu.outcome").asText());
  }

  @Test
  @DisplayName("Not found and failure")
  void notFoundAndFailure() {
    assertEquals("not_found", outcome(end(404, false)));
    assertEquals("failure", outcome(end("504", true)));
  }

  @Test
  @DisplayName("Handled not found and handled success")
  void handledNotFoundAndHandledSuccess() {
    assertEquals("not_found", outcome(end(404, true)));
    assertEquals("success", outcome(end(200, true)));
  }

  @Test
  @DisplayName("Application outcome")
  void applicationOutcome() {
    Trace trace = end(402, false);
    trace.outcome = "declined";
    assertEquals("declined", outcome(trace));
  }

  @Test
  @DisplayName("Rejected application outcome")
  void rejectedApplicationOutcome() {
    Trace trace = end(200, false);
    trace.outcome = "Not Ok";
    assertEquals("success", outcome(trace));
    assertEquals(List.of("outcome"), trace.warnings.stream().map(w -> w.substring(0, w.indexOf('|'))).toList());
  }

  @Test
  @DisplayName("Response of unknown length")
  void responseOfUnknownLength() {
    Trace trace = end(200, false);
    trace.messageAttributes = new Attributes.Http("GET", "/x", null).header("Content-Length", "412");
    assertFalse(trace.run().has("http.response.body.size"));
    trace.payload = new TracePointFields.Held(OptionalLong.of(14), "application/json");
    assertEquals(14, trace.run().get("http.response.body.size").asInt());
  }

  @Test
  @DisplayName("Unusable status")
  void unusableStatus() {
    Trace trace = end("abc", false);
    JsonNode event = trace.run();
    assertFalse(event.has("http.response.status_code"));
    assertEquals("success", event.get("tenavu.outcome").asText());
    assertEquals(1, trace.warnings.size());
    assertTrue(trace.warnings.get(0).startsWith("status|"));
    assertFalse(trace.warnings.get(0).contains("abc"));

    Trace none = end(null, false);
    none.run();
    assertTrue(none.warnings.isEmpty());
    for (Object bad : new Object[] {99, 600, "99", "1000", 200.5, "20 "}) {
      Trace other = end(bad, false);
      assertFalse(other.run().has("http.response.status_code"), String.valueOf(bad));
      assertEquals(1, other.warnings.size(), String.valueOf(bad));
    }
    assertEquals(204, end(new java.math.BigDecimal("204"), false).run().get("http.response.status_code").asInt());
    var whole = end(404.0, false).run();
    assertEquals(404, whole.get("http.response.status_code").asInt());
    assertEquals("not_found", whole.get("tenavu.outcome").asText());
    assertEquals(201, end(201.0f, false).run().get("http.response.status_code").asInt());
  }

  @Test
  @DisplayName("Duration of an end, and none elsewhere")
  void duration() {
    Trace trace = end(200, false);
    trace.duration = 250L;
    assertEquals(250, trace.run().get("tenavu.duration_ms").asInt());
    Trace start = request();
    start.duration = 250L;
    assertFalse(start.run().has("tenavu.duration_ms"));
    Trace consumer = new Trace("consumer.end");
    consumer.duration = 7L;
    assertEquals(7, consumer.run().get("tenavu.duration_ms").asInt());
  }

  @Test
  @DisplayName("Scheduler")
  void scheduler() {
    Trace trace = new Trace("consumer.start");
    trace.source = Triggers.of("mule", "scheduler");
    JsonNode event = trace.run();
    assertEquals("timer", event.get("tenavu.trigger").asText());
    event.fieldNames().forEachRemaining(name -> assertFalse(name.startsWith("messaging."), name));
  }

  @Test
  @DisplayName("VM listener")
  void vmListener() {
    Trace trace = new Trace("consumer.start").held(3, "text/plain; charset=UTF-8");
    trace.source = Triggers.of("vm", "listener");
    trace.messageAttributes = new Attributes.Vm();
    JsonNode event = trace.run();
    assertEquals("messaging", event.get("tenavu.trigger").asText());
    assertEquals("vm", event.get("messaging.system.name").asText());
    assertEquals("orders-queue", event.get("messaging.destination.name").asText());
    assertEquals("text/plain", event.get("tenavu.media_type").asText());
    assertEquals(3, event.get("messaging.message.body.size").asInt());
  }

  @Test
  @DisplayName("No source")
  void noSource() {
    assertEquals("other", new Trace("consumer.start").run().get("tenavu.trigger").asText());
  }

  @Test
  @DisplayName("Handled error")
  void handledError() {
    Trace trace = new Trace("consumer.end");
    trace.error = Errors.of("APP", "FAILED", "synthetic", null, null);
    assertEquals("failure", outcome(trace));
    assertEquals("success", outcome(new Trace("consumer.end")));
  }

  @Test
  @DisplayName("Call point outside the scope")
  void callPointOutsideTheScope() {
    Trace trace = new Trace("client.end");
    trace.duration = 5L;
    JsonNode event = trace.run();
    assertFalse(event.has("tenavu.trace_point"));
    assertFalse(event.has("tenavu.duration_ms"));
    assertEquals(1, trace.warnings.size());
    assertTrue(trace.warnings.get(0).contains("log-request"));
  }

  @Test
  @DisplayName("Triggers of every source")
  void triggers() {
    assertEquals("messaging", Triggers.of("jms", "listener").trigger());
    assertEquals("anypoint-mq", Triggers.of("anypoint-mq", "subscriber").system());
    assertEquals("email", Triggers.of("email", "listener-imap").trigger());
    assertEquals("file", Triggers.of("sftp", "listener").trigger());
    assertEquals("other", Triggers.of("http", "listener").trigger());
    assertEquals("other", Triggers.of(null, "x").trigger());
  }
}
