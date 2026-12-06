/*
 * The properties tenavu.api.layer and tenavu.business_key.adopt. Each test is named after a
 * scenario of the business-trail spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SettingsTest {

  private static Settings of(Map<String, String> properties) {
    return Settings.of(name -> Optional.ofNullable(properties.get(name)));
  }

  @Test
  @DisplayName("Wrong layer")
  void wrongLayer() {
    for (String value : List.of("Process", "process ", " system", "api", "EXPERIENCE")) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
          () -> of(Map.of("tenavu.api.layer", value)), value);
      assertTrue(e.getMessage().contains("tenavu.api.layer"));
    }
    for (String value : List.of("experience", "process", "system")) {
      assertEquals(value, of(Map.of("tenavu.api.layer", value)).apiLayer());
    }
    assertNull(of(Map.of()).apiLayer());
    assertNull(of(Map.of("tenavu.api.layer", "")).apiLayer());
  }

  @Test
  @DisplayName("Wrong value")
  void wrongValue() {
    for (String value : List.of("yes", "TRUE", "false ", "1")) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
          () -> of(Map.of("tenavu.business_key.adopt", value)), value);
      assertTrue(e.getMessage().contains("tenavu.business_key.adopt"));
    }
  }

  @Test
  @DisplayName("Experience layer: adopting is off by default there only, and the property overrides")
  void adoptByDefault() {
    assertTrue(of(Map.of()).adopt());
    assertTrue(of(Map.of("tenavu.api.layer", "process")).adopt());
    assertTrue(of(Map.of("tenavu.api.layer", "system", "tenavu.business_key.adopt", "")).adopt());
    assertEquals(false, of(Map.of("tenavu.api.layer", "experience")).adopt());
    assertTrue(of(Map.of("tenavu.api.layer", "experience", "tenavu.business_key.adopt", "true")).adopt());
    assertEquals(false, of(Map.of("tenavu.business_key.adopt", "false")).adopt());
  }

  private static Automatic automatic(Map<String, String> properties) {
    return Automatic.of(name -> Optional.ofNullable(properties.get(name)));
  }

  @Test
  @DisplayName("Wrong value")
  void wrongSwitch() {
    for (String name : List.of("tenavu.trace.flows.enabled", "tenavu.trace.calls.enabled")) {
      for (String value : List.of("yes", "TRUE", "true ", " false", "1")) {
        IllegalArgumentException e =
            assertThrows(IllegalArgumentException.class, () -> automatic(Map.of(name, value)), value);
        assertEquals(name + " must be true or false", e.getMessage());
      }
    }
    for (Map<String, String> off : List.of(Map.<String, String>of(),
        Map.of("tenavu.trace.flows.enabled", "", "tenavu.trace.calls.enabled", "false"),
        // With both switches off nothing else is read.
        Map.of("tenavu.trace.calls.connectors", "salesforce"))) {
      assertEquals(Automatic.OFF, automatic(off));
    }
    assertTrue(automatic(Map.of("tenavu.trace.flows.enabled", "true")).flows());
    assertTrue(automatic(Map.of("tenavu.trace.calls.enabled", "true")).calls());
  }

  @Test
  @DisplayName("Unknown name")
  void unknownConnector() {
    for (String value : List.of("http,salesforce", "HTTP", "http;db")) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
          () -> automatic(Map.of("tenavu.trace.calls.enabled", "true", "tenavu.trace.calls.connectors", value)));
      assertTrue(e.getMessage().startsWith("tenavu.trace.calls.connectors "), e.getMessage());
      assertTrue(!e.getMessage().contains(value), e.getMessage());
    }
    assertEquals(Set.of("http", "db"), automatic(Map.of("tenavu.trace.calls.enabled", "true",
        "tenavu.trace.calls.connectors", " db, ,http ")).connectors());
    assertEquals(Set.of("http", "wsc", "db", "jms", "vm", "anypoint-mq", "sftp", "file"),
        automatic(Map.of("tenavu.trace.calls.enabled", "true", "tenavu.trace.calls.connectors", " , ")).connectors());
    assertEquals(Set.of("health-flow", "ping-flow"), automatic(Map.of("tenavu.trace.flows.enabled", "true",
        "tenavu.trace.flows.exclude", " health-flow, ,ping-flow")).exclude());
  }

  @Test
  @DisplayName("Wrong value")
  void wrongSummarySwitch() {
    for (String value : List.of("no", "TRUE", "false ", "0")) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
          () -> of(Map.of("tenavu.summary.enabled", value)), value);
      assertEquals("tenavu.summary.enabled must be true or false", e.getMessage());
    }
    assertTrue(of(Map.of()).summary());
    assertTrue(of(Map.of("tenavu.summary.enabled", "")).summary());
    assertTrue(of(Map.of("tenavu.summary.enabled", "true")).summary());
    assertEquals(false, of(Map.of("tenavu.summary.enabled", "false")).summary());
  }

  @Test
  @DisplayName("Debug session")
  void debugSession() {
    Settings off = of(Map.of());
    assertEquals(DebugSession.Config.OFF, off.debug());
    Settings on = Settings.of(name -> java.util.Optional.ofNullable(Map.of("tenavu.debug.client_ids", " c1 ,c1,c2",
        "tenavu.debug.until", "2026-12-06T13:00:00Z").get(name)), java.time.Instant.parse("2026-12-06T12:00:00Z"));
    assertEquals(List.of("c1", "c2"), on.debug().clientIds());
    assertTrue(on.debug().on());
    for (String until : List.of("tomorrow", "2026-12-06T13:00Z", "2026-12-06t13:00:00z", "2026-02-30T13:00:00Z")) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
          () -> Settings.of(name -> java.util.Optional.ofNullable(Map.of("tenavu.debug.until", until).get(name))),
          until);
      assertTrue(e.getMessage().contains("tenavu.debug.until"));
      assertEquals(false, e.getMessage().contains(until));
    }
  }
}
