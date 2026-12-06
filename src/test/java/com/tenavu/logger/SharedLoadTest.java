/*
 * The properties an application must give for the connector to deploy, read by Shared.load without
 * a runtime. Each test is a failed deployment of a src/it application that this class replaces: the
 * message that names the property, and nothing loaded when a property is wrong.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SharedLoadTest {

  @TempDir
  Path folder;

  private Shared.Loaded load(Map<String, String> given) throws IOException {
    Map<String, String> properties = new HashMap<>(Map.of("app.name", "orders", "tenavu.environment.name", "test"));
    properties.putAll(given);
    ClassLoader application = new URLClassLoader(new URL[] {folder.toUri().toURL()}, null);
    return Shared.load(name -> Optional.ofNullable(properties.get(name)), () -> application);
  }

  private String failure(Map<String, String> given) throws IOException {
    return assertThrows(IllegalStateException.class, () -> load(given)).getMessage();
  }

  @Test
  @DisplayName("Complete properties load")
  void loads() throws IOException {
    assertEquals("test", load(Map.of()).environment());
  }

  @Test
  @DisplayName("No environment name")
  void noEnvironment() throws IOException {
    for (String value : new String[] {"", null}) {
      Map<String, String> given = new HashMap<>();
      given.put("tenavu.environment.name", value);
      assertTrue(failure(given).contains("tenavu-logger needs the property tenavu.environment.name, "
          + "which is absent or empty"));
    }
  }

  @Test
  @DisplayName("Misspelt payload switch")
  void payloadSwitch() throws IOException {
    for (String value : new String[] {"yes", "", "TRUE"}) {
      assertTrue(failure(Map.of("tenavu.payload.enabled", value)).contains("tenavu.payload.enabled must be true or false"),
          value);
    }
  }

  @Test
  @DisplayName("Wrong layer")
  void wrongLayer() throws IOException {
    assertTrue(failure(Map.of("tenavu.api.layer", "middle"))
        .contains("tenavu.api.layer must be experience, process or system"));
  }

  @Test
  @DisplayName("Policy broken: the file and the key are named")
  void policyBroken() throws IOException {
    Files.createDirectories(folder.resolve("tenavu"));
    Files.writeString(folder.resolve("tenavu/policy.yaml"), "tenavu_policy: 1\nmood: happy\n");
    String message = failure(Map.of());
    assertTrue(message.contains("tenavu-logger cannot load the data policy. Invalid "), message);
    assertTrue(message.contains("tenavu/policy.yaml"), message);
    assertTrue(message.contains("unknown key 'mood'"), message);
  }
}
