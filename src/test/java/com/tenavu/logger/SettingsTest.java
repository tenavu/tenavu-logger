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
}
