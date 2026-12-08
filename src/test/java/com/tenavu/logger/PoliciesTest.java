/*
 * The cache of the loaded policy and the names the hash key is read by. The plain property is
 * shown in a runtime by log-content-test-suite; the Secure Configuration Properties module is not tested.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PoliciesTest {

  private static Function<String, Optional<String>> lookup(Map<String, String> properties) {
    return Policies.lookup(name -> Optional.ofNullable(properties.get(name)));
  }

  @Test
  @DisplayName("Secure property, No key: the secure name first, then the plain one")
  void hashKeyNames() {
    String key = "tenavu.policy.hash_key";
    assertEquals(Optional.of("a"), lookup(Map.of("secure::" + key, "a", key, "b")).apply(key));
    assertEquals(Optional.of("b"), lookup(Map.of(key, "b")).apply(key));
    assertEquals(Optional.of("b"), lookup(Map.of("secure::" + key, "", key, "b")).apply(key));
    assertEquals(Optional.empty(), lookup(Map.of()).apply(key));
    // Only the key is read as a secure property.
    assertEquals(Optional.empty(),
        lookup(Map.of("secure::tenavu.policy.mode", "strict")).apply("tenavu.policy.mode"));
  }

  @Test
  @DisplayName("Several operations: one policy per application class loader")
  void onePolicyPerLoader() {
    ClassLoader first = new URLClassLoader(new URL[0], null);
    ClassLoader second = new URLClassLoader(new URL[0], null);
    assertSame(Policies.of(first, name -> Optional.empty()), Policies.of(first, name -> Optional.empty()));
    assertNotSame(Policies.of(first, name -> Optional.empty()), Policies.of(second, name -> Optional.empty()));
  }
}
