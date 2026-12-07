/*
 * The registered object's initialise(), without a runtime: what fails the deployment with a
 * switch on and what it never requires with both off. Each test is named after a scenario of the
 * automatic-events spec. The MUnit applications of src/it prove the registration in a runtime.
 */
package com.tenavu.logger;

import static com.tenavu.logger.Fakes.proxy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mule.runtime.api.component.ConfigurationProperties;
import org.mule.runtime.api.component.location.ConfigurationComponentLocator;
import org.mule.runtime.api.lifecycle.InitialisationException;
import org.mule.runtime.api.notification.NotificationListenerRegistry;
import org.mule.runtime.core.api.MuleContext;

class AutomaticRegistrationTest {

  @TempDir
  Path folder;

  private AutomaticRegistration registration(Map<String, String> properties) throws IOException {
    AutomaticRegistration registration = new AutomaticRegistration();
    registration.properties = new ConfigurationProperties() {
      @Override
      @SuppressWarnings("unchecked")
      public <T> Optional<T> resolveProperty(String key) {
        return (Optional<T>) Optional.ofNullable(properties.get(key));
      }

      @Override
      public Optional<Boolean> resolveBooleanProperty(String key) {
        return Optional.ofNullable(properties.get(key)).map(Boolean::valueOf);
      }

      @Override
      public Optional<String> resolveStringProperty(String key) {
        return Optional.ofNullable(properties.get(key));
      }
    };
    ClassLoader application = new URLClassLoader(new URL[] {folder.toUri().toURL()}, null);
    registration.muleContext = proxy(MuleContext.class, Map.of("getExecutionClassLoader", application));
    registration.notifications = proxy(NotificationListenerRegistry.class, Map.of());
    // An application with no element of the extension.
    registration.locator = proxy(ConfigurationComponentLocator.class, Map.of("findAllLocations", java.util.List.of()));
    return registration;
  }

  @Test
  @DisplayName("No environment name")
  void noEnvironmentName() throws IOException {
    for (String name : new String[] {"tenavu.trace.flows.enabled", "tenavu.trace.calls.enabled"}) {
      AutomaticRegistration registration = registration(Map.of(name, "true", "app.name", "orders"));
      InitialisationException e = assertThrows(InitialisationException.class, registration::initialise);
      assertTrue(e.getMessage().contains("tenavu.environment.name"), e.getMessage());
    }
  }

  @Test
  @DisplayName("Policy broken")
  void policyBroken() throws IOException {
    Files.createDirectories(folder.resolve("tenavu"));
    Files.writeString(folder.resolve("tenavu/policy.yaml"), "tenavu_policy: 1\nunknown_section: true\n");
    AutomaticRegistration registration = registration(Map.of("tenavu.trace.flows.enabled", "true",
        "tenavu.environment.name", "test", "app.name", "orders"));
    InitialisationException e = assertThrows(InitialisationException.class, registration::initialise);
    assertTrue(e.getMessage().contains("cannot load the data policy"), e.getMessage());
  }

  @Test
  @DisplayName("Wrong value: the registered object fails, naming the property")
  void wrongValue() throws IOException {
    AutomaticRegistration registration = registration(Map.of("tenavu.trace.flows.enabled", "yes"));
    InitialisationException e = assertThrows(InitialisationException.class, registration::initialise);
    assertTrue(e.getMessage().contains("tenavu.trace.flows.enabled must be true or false"), e.getMessage());
  }

  @Test
  @DisplayName("Nothing set: no property is required and nothing is intercepted")
  void nothingSet() throws IOException {
    AutomaticRegistration registration = registration(Map.of());
    assertDoesNotThrow(registration::initialise);
    assertFalse(registration.intercept(Fakes.operation("f/processors/0", "http", "request")));
    assertFalse(registration.intercept(Fakes.operation("f/processors/1", "apikit", "router")));
    registration.dispose();
  }
}
