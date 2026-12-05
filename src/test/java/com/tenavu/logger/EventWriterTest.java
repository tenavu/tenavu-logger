/*
 * The one JSON line and the thread context it never touches. Each test is named after a scenario
 * of the event-rendering spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class EventWriterTest {

  private final List<String> warnings = new ArrayList<>();
  private final Warnings sink = (field, rule, message) -> warnings.add(field + "|" + rule);

  @AfterEach
  void clearContext() {
    MDC.clear();
  }

  private static Trace request() {
    Trace trace = new Trace("server.start").held(412, "application/json");
    trace.messageAttributes = new Attributes.Http("POST", "/orders", null).header("client_id", "abc");
    trace.run();
    return trace;
  }

  @Test
  @DisplayName("Runtime's entries")
  void runtimesEntries() {
    MDC.put("correlationId", "mule-1");
    Trace trace = request();
    RecordingLogger logger = new RecordingLogger(true);
    EventWriter.write(logger, Severity.INFO, trace.built, sink);
    logger.info("a later line");
    assertEquals(List.of(trace.line, "a later line"), logger.messages);
    assertEquals(List.of(Map.of("correlationId", "mule-1"), Map.of("correlationId", "mule-1")), logger.contexts);
    assertEquals(Map.of("correlationId", "mule-1"), MDC.getCopyOfContextMap());
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Appender fails")
  void appenderFails() {
    MDC.put("correlationId", "mule-1");
    Trace trace = request();
    RecordingLogger logger = new RecordingLogger(false);
    logger.failing = true;
    EventWriter.write(logger, Severity.INFO, trace.built, sink);
    assertEquals(Map.of("correlationId", "mule-1"), MDC.getCopyOfContextMap());
    assertEquals(List.of("event|write"), warnings);
  }
}
