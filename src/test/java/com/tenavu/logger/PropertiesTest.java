/*
 * The properties tenavu.log.format and tenavu.log.headers. Each test is named after a scenario of
 * the event-rendering or trace-point-context spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PropertiesTest {

  private static Settings of(Map<String, String> properties) {
    return Settings.of(name -> Optional.ofNullable(properties.get(name)));
  }

  @Test
  @DisplayName("Default")
  void defaults() {
    for (Map<String, String> properties : List.of(Map.<String, String>of(),
        Map.of("tenavu.log.format", "", "tenavu.log.headers", ""))) {
      Settings settings = of(properties);
      assertEquals(Settings.Format.JSON, settings.format());
      assertEquals(List.of("content-type", "accept", "user-agent", "x-correlation-id"), settings.headers());
    }
    assertEquals(Settings.Format.TEXT, of(Map.of("tenavu.log.format", "text")).format());
    assertEquals(Settings.Format.JSON, of(Map.of("tenavu.log.format", "json")).format());
  }

  @Test
  @DisplayName("Wrong value")
  void wrongValue() {
    for (String value : List.of("TEXT", "yaml", " text", "json,text")) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
          () -> of(Map.of("tenavu.log.format", value)));
      assertTrue(e.getMessage().contains("tenavu.log.format"));
    }
  }

  @Test
  @DisplayName("Own list")
  void ownList() {
    assertEquals(List.of("x-request-id", "accept"), of(Map.of("tenavu.log.headers", "X-Request-Id,accept,ACCEPT"))
        .headers());
  }

  @Test
  @DisplayName("Wrong list")
  void wrongList() {
    for (String value : List.of("accept,,user agent", "accept,", ",accept", "a:b", "accept, x", "é")) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
          () -> of(Map.of("tenavu.log.headers", value)), value);
      assertTrue(e.getMessage().contains("tenavu.log.headers"));
    }
  }
}
