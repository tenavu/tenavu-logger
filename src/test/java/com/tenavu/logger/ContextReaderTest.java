/*
 * The context reader, over fake attribute classes. Each test is named after a scenario of the
 * trace-point-context spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ContextReaderTest {

  @Test
  @DisplayName("Getter throws")
  void getterThrows() {
    Trace trace = new Trace("server.start");
    trace.messageAttributes = new Attributes.Throwing();
    JsonNode event = trace.run();
    assertEquals("GET", event.get("http.request.method").asText());
    assertFalse(event.has("tenavu.client.id"));
    assertEquals(1, trace.warnings.size(), trace.warnings.toString());
    assertTrue(trace.warnings.get(0).startsWith("tenavu.client.id|context|"), trace.warnings.get(0));
    // The exception's message can hold data; only its class is named.
    assertFalse(trace.warnings.get(0).contains("secret-value"));
  }

  @Test
  @DisplayName("Not an HTTP flow")
  void notAnHttpFlow() {
    Trace trace = new Trace("server.start");
    trace.messageAttributes = new Attributes.Other();
    JsonNode event = trace.run();
    assertTrue(trace.warnings.isEmpty());
    event.fieldNames().forEachRemaining(name -> assertFalse(name.startsWith("http."), name));
    assertEquals("server.start", event.get("tenavu.trace_point").asText());
  }

  @Test
  @DisplayName("Nothing to take: no attributes, no getter, a null result")
  void nothingToTake() {
    ContextReader reader = new ContextReader();
    Warnings none = (field, rule, message) -> {
      throw new AssertionError(field);
    };
    assertNull(reader.read(null, "getMethod", "f", none));
    assertNull(reader.read(new Attributes.Other(), "getMethod", "f", none));
    assertNull(reader.text(new Attributes.Http(null, null, null), "getMethod", "f", none));
    assertFalse(reader.has(new Attributes.Other(), "getMethod"));
    assertTrue(reader.has(new Attributes.Http("GET", "/", null), "getMethod"));
  }

  @Test
  @DisplayName("Headers are found whatever the case of the name, with every value")
  void headersByAnyCase() {
    Attributes.Http http = new Attributes.Http("GET", "/", null).header("Accept", "a/b", "c/d");
    assertEquals(List.of("a/b", "c/d"), ContextReader.header(http.getHeaders(), "ACCEPT"));
    assertEquals(List.of(), ContextReader.header(http.getHeaders(), "missing"));
  }
}
