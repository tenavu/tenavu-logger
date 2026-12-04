/*
 * What DEBUG adds, by the event's own level, and what an event at INFO never reads. Each test is
 * named after a scenario of the trace-point-context spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DebugDetailsTest {

  private static Trace request(Severity severity) {
    Trace trace = new Trace("server.start").at(severity);
    trace.messageAttributes = new Attributes.Http("POST", "/p", "token=abc&q=1")
        .header("Accept", "application/json").header("Authorization", "Bearer secret-value")
        .header("X-Request-Id", "7");
    return trace;
  }

  @Test
  @DisplayName("Request details")
  void requestDetails() {
    Trace trace = request(Severity.DEBUG);
    JsonNode event = trace.run();
    assertEquals("application/json", event.get("http.request.header.accept").get(0).asText());
    assertFalse(event.has("http.request.header.authorization"));
    assertFalse(event.has("http.request.header.x-request-id"));
    assertEquals("token=REDACTED&q=1", event.get("url.query").asText());
    assertTrue(event.get("tenavu.masked_fields").toString().contains("url.query"));
    assertFalse(trace.line.contains("secret-value"));
  }

  @Test
  @DisplayName("Own list")
  void ownList() {
    Trace trace = request(Severity.DEBUG);
    trace.headers = List.of("x-request-id");
    JsonNode event = trace.run();
    assertEquals(List.of("7"), List.of(event.get("http.request.header.x-request-id").get(0).asText()));
    assertEquals(1, event.get("http.request.header.x-request-id").size());
    assertFalse(event.has("http.request.header.accept"));
  }

  @Test
  @DisplayName("A floor name in the list never goes through")
  void floorNameInTheList() {
    Trace trace = request(Severity.DEBUG);
    trace.headers = List.of("authorization");
    trace.run();
    assertFalse(trace.line.contains("secret-value"));
    assertFalse(trace.line.contains("http.request.header.authorization"));
  }

  @Test
  @DisplayName("INFO reads nothing more")
  void infoReadsNothingMore() {
    Attributes.Counting attributes = new Attributes.Counting();
    Trace trace = new Trace("server.start").at(Severity.INFO);
    trace.messageAttributes = attributes;
    // A payload that throws when it is read, at a level that must not read it.
    trace.payloadEnabled = true;
    trace.payloadValue = new ContentReader.Source(new Object() {
      @Override
      public String toString() {
        throw new AssertionError("the payload was read");
      }
    }, "application/json", StandardCharsets.UTF_8);
    JsonNode event = trace.run();
    assertEquals(0, attributes.queryCalls);
    assertTrue(trace.warnings.isEmpty(), trace.warnings.toString());
    assertFalse(event.has("url.query"));
    assertFalse(event.has("tenavu.payload"));
    event.fieldNames().forEachRemaining(name -> assertFalse(name.startsWith("http.request.header."), name));
  }

  @Test
  @DisplayName("The stack trace follows the event's level")
  void stackTraceByLevel() {
    for (Severity severity : Severity.values()) {
      Trace trace = new Trace("error").at(severity);
      trace.error = Errors.of("APP", "X", "d", null, Errors.cause());
      assertEquals(severity.isDiagnostic(), trace.run().has("exception.stacktrace"), severity.name());
    }
  }

  @Test
  @DisplayName("Payload only on server and consumer points")
  void otherTracePoints() {
    for (String point : List.of("internal", "error", "server.start", "server.end", "consumer.start",
        "consumer.end")) {
      Trace trace = new Trace(point).at(Severity.DEBUG);
      trace.payloadEnabled = true;
      trace.payloadValue = new ContentReader.Source("{\"a\":1}", "application/json", StandardCharsets.UTF_8);
      boolean flow = point.startsWith("server") || point.startsWith("consumer");
      assertEquals(flow, trace.run().has("tenavu.payload"), point);
    }
    Trace none = new Trace(null).at(Severity.DEBUG);
    none.payloadEnabled = true;
    none.payloadValue = new ContentReader.Source("{\"a\":1}", "application/json", StandardCharsets.UTF_8);
    assertFalse(none.run().has("tenavu.payload"));
  }
}
