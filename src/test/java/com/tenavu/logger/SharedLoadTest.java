/*
 * The properties an application must give for the connector to deploy, read by Shared.load without
 * a runtime. Each test is a failed deployment of an application this class replaced (whole ones are in
 * tenavu/tenavu-tests, src/it/tenavu-logger): the
 * message that names the property, and nothing loaded when a property is wrong.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenavu.logger.internal.policy.CapturingLogs;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mule.runtime.api.component.location.ConfigurationComponentLocator;
import org.mule.runtime.core.api.MuleContext;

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

  /** With the element: its values are read at the first use, the properties given now are checked now. */
  private Shared.Loaded withElement(Map<String, String> properties, Map<String, String> element) throws IOException {
    Map<String, String> all = new HashMap<>(Map.of("app.name", "orders"));
    all.putAll(properties);
    ClassLoader application = new URLClassLoader(new URL[] {folder.toUri().toURL()}, null);
    return Shared.load(name -> Optional.ofNullable(all.get(name)), () -> application, () -> element);
  }

  @Test
  @DisplayName("The element gives the environment and the property is not set")
  void environmentFromTheElement() throws IOException {
    Shared.Loaded loaded = withElement(Map.of(), Map.of("tenavu.environment.name", "prod"));
    assertTrue(loaded.usable());
    assertEquals("prod", loaded.environment());
  }

  @Test
  @DisplayName("The element and the property give the same value")
  void sameValue() throws IOException {
    Shared.Loaded loaded = withElement(Map.of("tenavu.environment.name", "prod"),
        Map.of("tenavu.environment.name", "prod"));
    assertEquals("prod", loaded.environment());
  }

  @Test
  @DisplayName("The element and the property give different values: the field and the property are named, not the values")
  void differentValues() throws IOException {
    Shared.Loaded loaded = withElement(Map.of("tenavu.environment.name", "prod"),
        Map.of("tenavu.environment.name", "test"));
    assertFalse(loaded.usable());
    String message = assertThrows(IllegalStateException.class, loaded::environment).getMessage();
    assertTrue(message.contains("environmentName of tenavu-logger:config and the property tenavu.environment.name "
        + "give different values"), message);
    assertFalse(message.contains("prod") || message.contains("test"), message);
  }

  @Test
  @DisplayName("An element with no environment and no property: nothing is usable, and the message names both")
  void nothingAnywhere() throws IOException {
    Shared.Loaded loaded = withElement(Map.of(), Map.of());
    assertFalse(loaded.usable());
    String message = assertThrows(IllegalStateException.class, loaded::environment).getMessage();
    assertTrue(message.contains("tenavu.environment.name"), message);
  }

  @Test
  @DisplayName("A wrong property is still a failed deployment when the application has the element")
  void wrongPropertyWithElement() {
    assertThrows(IllegalStateException.class, () -> withElement(Map.of("tenavu.api.layer", "middle"),
        Map.of("tenavu.environment.name", "prod")));
  }

  @Test
  @DisplayName("Every other field of the element is read: version, layer, switches and headers")
  void otherFields() throws IOException {
    Shared.Loaded loaded = withElement(Map.of(), Map.of("tenavu.environment.name", "prod",
        "tenavu.service.version", "1.4.2", "tenavu.api.layer", "system", "tenavu.payload.enabled", "true",
        "tenavu.summary.enabled", "false", "tenavu.business_key.adopt", "false", "tenavu.log.headers", "x-one"));
    assertEquals("1.4.2", loaded.serviceVersion());
    assertEquals("system", loaded.settings().apiLayer());
    assertTrue(loaded.payloadEnabled());
    assertFalse(loaded.settings().summary());
    assertFalse(loaded.settings().adopt());
    assertEquals(java.util.List.of("x-one"), loaded.settings().headers());
  }

  @Test
  @DisplayName("A wrong value in the element fails with the property's own message, at its first use")
  void wrongValueInTheElement() throws IOException {
    Shared.Loaded loaded = withElement(Map.of(), Map.of("tenavu.environment.name", "prod", "tenavu.api.layer", "middle"));
    assertFalse(loaded.usable());
    assertTrue(assertThrows(IllegalStateException.class, loaded::settings).getMessage()
        .contains("tenavu.api.layer must be experience, process or system"));
  }

  @Test
  @DisplayName("An element that cannot be read is not kept as one with no value: the next use reads it")
  void unreadElementIsReadLater() throws IOException {
    int[] reads = {0};
    ClassLoader application = new URLClassLoader(new URL[] {folder.toUri().toURL()}, null);
    Shared.Loaded loaded = Shared.load(name -> Optional.ofNullable(Map.of("app.name", "orders").get(name)),
        () -> application, () -> {
          if (reads[0]++ == 0) {
            throw new Shared.Unread("tenavu-logger: not there yet");
          }
          return Map.of("tenavu.environment.name", "prod");
        });
    assertFalse(loaded.usable());
    assertTrue(loaded.usable());
    assertEquals("prod", loaded.environment());
  }

  @Test
  @DisplayName("Any other failure of the element is unusable settings, never an exception of the flow")
  void otherFailure() throws IOException {
    ClassLoader application = new URLClassLoader(new URL[] {folder.toUri().toURL()}, null);
    Shared.Loaded loaded = Shared.load(name -> Optional.ofNullable(Map.of("app.name", "orders").get(name)),
        () -> application, () -> {
          throw new IllegalArgumentException("a value");
        });
    assertFalse(loaded.usable());
    String message = assertThrows(IllegalStateException.class, loaded::environment).getMessage();
    assertTrue(message.contains("IllegalArgumentException") && !message.contains("a value"), message);
  }

  @Test
  @DisplayName("Two elements fail the deployment and both are named; one or none do not")
  void twoElements() {
    assertEquals(null, Shared.elementName(java.util.List.of()));
    assertEquals("one", Shared.elementName(java.util.List.of(element("one"))));
    String message = assertThrows(IllegalStateException.class,
        () -> Shared.elementName(java.util.List.of(element("second"), element("first")))).getMessage();
    assertTrue(message.contains("has 2: first, second"), message);
  }

  private static org.mule.runtime.api.component.location.ComponentLocation element(String name) {
    var identifier = org.mule.runtime.api.component.ComponentIdentifier.builder().namespace("tenavu-logger")
        .name("config").build();
    var typed = proxy(org.mule.runtime.api.component.TypedComponentIdentifier.class, Map.of("getIdentifier", identifier));
    return proxy(org.mule.runtime.api.component.location.ComponentLocation.class,
        Map.of("getLocation", name, "getComponentIdentifier", typed));
  }

  private static <T> T proxy(Class<T> type, Map<String, Object> answers) {
    return type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
        (self, method, arguments) -> answers.get(method.getName())));
  }

  @Test
  @DisplayName("A deployment prepares the first event once, and not when the properties are wrong")
  void preparesOnce() throws IOException {
    ClassLoader application = new URLClassLoader(new URL[] {folder.toUri().toURL()}, null);
    MuleContext context = Fakes.proxy(MuleContext.class, Map.of("getExecutionClassLoader", application));
    ConfigurationComponentLocator locator = Fakes.proxy(ConfigurationComponentLocator.class, Map.of());
    Map<String, String> properties = new HashMap<>(Map.of("app.name", "orders"));
    String prepared = "DEBUG tenavu-logger: the first event is prepared, 5 built and not written";
    CapturingLogs.messages().clear();
    assertThrows(IllegalStateException.class,
        () -> Shared.of(name -> Optional.ofNullable(properties.get(name)), context, locator));
    assertFalse(CapturingLogs.messages().contains(prepared));
    properties.put("tenavu.environment.name", "test");
    for (int i = 0; i < 2; i++) {
      Shared.of(name -> Optional.ofNullable(properties.get(name)), context, locator);
    }
    assertEquals(1, Collections.frequency(CapturingLogs.messages(), prepared));
  }
}
