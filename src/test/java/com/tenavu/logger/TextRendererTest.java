/*
 * The text rendering and the thread context. Each test is named after a scenario of the
 * event-rendering spec; every event is checked against the pinned schema.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class TextRendererTest {

  private final List<String> warnings = new ArrayList<>();
  private final Warnings sink = (field, rule, message) -> warnings.add(field + "|" + rule);

  @AfterEach
  void clean() {
    MDC.clear();
  }

  private static Trace request() {
    Trace trace = new Trace("server.start").held(412, "application/json");
    trace.messageAttributes = new Attributes.Http("POST", "/orders", null).header("client_id", "abc");
    return trace;
  }

  private static String text(Trace trace, boolean debug) {
    trace.run();
    return TextRenderer.render(trace.built.fields(), debug);
  }

  @Test
  @DisplayName("One event, two renderings")
  void oneEventTwoRenderings() {
    Trace trace = request();
    trace.run();
    Map<String, Object> event = trace.built.fields();
    String line = TextRenderer.render(event, false);
    assertEquals(1, line.lines().count());
    for (String key : event.keySet()) {
      boolean left = List.of("timestamp", "severity_text", "severity_number", "body", "tenavu.correlation_id",
          "tenavu.trace_point", "service.name", "service.version", "deployment.environment.name",
          "tenavu.contract.version").contains(key);
      assertEquals(!left, line.contains(" " + key + "="), key + " in " + line);
    }
    assertTrue(line.contains("http.request.method=POST"));
    assertTrue(line.contains(" server.start synthetic\\ message") || line.contains(" server.start synthetic message "));
  }

  @Test
  @DisplayName("Awkward values")
  void awkwardValues() {
    Trace trace = request();
    trace.attributes = Map.of("com.acme.note", "a b=\"c\"");
    trace.run();
    Map<String, Object> event = trace.built.fields();
    event.put("body", "Line one\nline \"two\"");
    String line = TextRenderer.render(event, false);
    assertEquals(1, line.lines().count());
    assertTrue(line.contains("Line one\\nline \"two\" correlation_id="), line);
    assertTrue(line.contains(" com.acme.note=\"a b=\\\"c\\\"\""), line);
  }

  @Test
  @DisplayName("Key order")
  void keyOrder() {
    Trace trace = request();
    trace.run();
    String line = TextRenderer.render(trace.built.fields(), false);
    assertTrue(line.indexOf(" http.request.method=") < line.indexOf(" http.route="), line);
    assertTrue(line.indexOf(" http.route=") < line.indexOf(" tenavu.client.id="), line);
    assertTrue(line.indexOf(" tenavu.flow.name=") < line.indexOf(" tenavu.media_type="), line);
  }

  @Test
  @DisplayName("Control character")
  void controlCharacter() {
    Trace trace = request();
    trace.run();
    Map<String, Object> event = trace.built.fields();
    event.put("body", "a\rb c");
    String line = TextRenderer.render(event, false);
    assertEquals(1, line.lines().count());
    assertTrue(line.contains("a\\rb\\u2028c correlation_id="), line);
  }

  @Test
  @DisplayName("Full correlation id")
  void fullCorrelationId() {
    Trace trace = request();
    trace.run();
    Map<String, Object> event = trace.built.fields();
    event.put("tenavu.correlation_id", "c".repeat(120));
    assertTrue(TextRenderer.render(event, false).contains("correlation_id=" + "c".repeat(120)));
  }

  @Test
  @DisplayName("INFO")
  void info() {
    Trace trace = request();
    trace.payloadEnabled = false;
    trace.attributes = null;
    trace.run();
    Map<String, Object> event = trace.built.fields();
    event.put("tenavu.content", Map.of("a", 1));
    String message = TextRenderer.render(event, false);
    assertEquals(1, message.lines().count());
    assertFalse(message.contains("content"));
  }

  @Test
  @DisplayName("DEBUG")
  void debug() {
    Trace trace = request().at(Severity.DEBUG);
    trace.run();
    Map<String, Object> event = trace.built.fields();
    event.put("tenavu.content", Map.of("a", 1));
    String message = TextRenderer.render(event, true);
    assertEquals(2, message.lines().count());
    assertEquals("    content={\"a\":1}", message.lines().toList().get(1));
  }

  @Test
  @DisplayName("Masked value")
  void maskedValue() {
    Trace trace = request().at(Severity.DEBUG);
    trace.payloadEnabled = true;
    trace.payloadValue = new ContentReader.Source("{\"card\":\"4111111111111111\",\"ok\":1}",
        "application/json", java.nio.charset.StandardCharsets.UTF_8);
    String message = text(trace, true);
    assertFalse(message.contains("4111111111111111"), message);
    assertTrue(message.contains("payload="), message);
  }

  @Test
  @DisplayName("Fields for an appender: every field is in the thread context while the line is written")
  void fieldsForAnAppender() {
    Trace trace = request();
    trace.run();
    RecordingLogger logger = new RecordingLogger(false);
    EventWriter.write(logger, Severity.INFO, trace.built, Settings.Format.TEXT, sink);
    assertEquals(1, logger.messages.size());
    Map<String, String> context = logger.contexts.get(0);
    assertEquals("server.start", context.get("tenavu.trace_point"));
    assertEquals("POST", context.get("http.request.method"));
    assertEquals("412", context.get("http.request.body.size"));
    assertEquals("9", context.get("severity_number"));
    assertEquals("orders-api", context.get("service.name"));
  }

  @Test
  @DisplayName("Restored")
  void restored() {
    MDC.put("correlationId", "mule-1");
    Trace trace = request();
    trace.run();
    RecordingLogger logger = new RecordingLogger(false);
    EventWriter.write(logger, Severity.INFO, trace.built, Settings.Format.TEXT, sink);
    assertEquals(Map.of("correlationId", "mule-1"), MDC.getCopyOfContextMap());
    MDC.clear();
    EventWriter.write(logger, Severity.INFO, trace.built, Settings.Format.TEXT, sink);
    assertTrue(MDC.getCopyOfContextMap() == null || MDC.getCopyOfContextMap().isEmpty());
  }

  @Test
  @DisplayName("Appender fails")
  void appenderFails() {
    MDC.put("correlationId", "mule-1");
    Trace trace = request();
    trace.run();
    RecordingLogger logger = new RecordingLogger(false);
    logger.failing = true;
    EventWriter.write(logger, Severity.INFO, trace.built, Settings.Format.TEXT, sink);
    assertEquals(Map.of("correlationId", "mule-1"), MDC.getCopyOfContextMap());
    assertEquals(List.of("event|write"), warnings);
  }

  @Test
  @DisplayName("json does not touch the thread context, and writes the line as it is")
  void jsonLeavesTheContextAlone() {
    Trace trace = request();
    trace.run();
    RecordingLogger logger = new RecordingLogger(true);
    EventWriter.write(logger, Severity.INFO, trace.built, Settings.Format.JSON, sink);
    assertEquals(List.of(trace.line), logger.messages);
    assertNull(logger.contexts.get(0));
  }

  @Test
  @DisplayName("text at DEBUG puts the nested lines in the message")
  void textAtDebug() {
    Trace trace = request().at(Severity.DEBUG);
    trace.payloadEnabled = true;
    trace.payloadValue = new ContentReader.Source("{\"a\":1}", "application/json",
        java.nio.charset.StandardCharsets.UTF_8);
    trace.run();
    RecordingLogger logger = new RecordingLogger(true);
    EventWriter.write(logger, Severity.DEBUG, trace.built, Settings.Format.TEXT, sink);
    assertEquals(2, logger.messages.get(0).lines().count());
    assertEquals("{\"a\":1}", logger.contexts.get(0).get("tenavu.payload"));
  }

  @Test
  @DisplayName("A null field is in the MDC as null")
  void nullInMdc() {
    Map<String, Object> event = new java.util.LinkedHashMap<>();
    event.put("body", "b");
    event.put("tenavu.content", null);
    assertEquals("null", TextRenderer.fields(event).get("tenavu.content"));
  }
}
