/*
 * The patterns of the shipped packs repeat no group without bound (contract section 2,
 * "Detectors"). Why: only shipped packs have patterns, so a bad one is caught here, by the build.
 */
package com.tenavu.logger.internal.policy;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

class ShippedPackTest {

  @Test
  void noPatternOfAShippedPackIsUnbounded() throws IOException {
    assertFalse(PolicyLoader.SHIPPED.isEmpty());
    for (String name : PolicyLoader.SHIPPED) {
      try (InputStream in = ShippedPackTest.class.getResourceAsStream("/com/tenavu/logger/packs/" + name + ".yaml")) {
        Map<?, ?> pack = (Map<?, ?>) new Load(LoadSettings.builder().build()).loadFromInputStream(in);
        // A shipped pack may list names only.
        List<?> detectors = pack.containsKey("detectors") ? (List<?>) pack.get("detectors") : List.of();
        for (Object detector : detectors) {
          String regex = (String) ((Map<?, ?>) detector).get("regex");
          assertFalse(Repetitions.unboundedOverAGroup(regex), name + ": " + regex);
        }
      }
    }
  }

  @ParameterizedTest
  @DisplayName("Unbounded repetition in a shipped pack")
  @ValueSource(strings = {"(x+x+)+y", "(?:ab)*c", "(a|b){2,}", "((a)b)++", "(?:[)]a)+?"})
  void unboundedRepetitionOfAGroup(String regex) {
    assertTrue(Repetitions.unboundedOverAGroup(regex));
  }

  @Test
  @DisplayName("Unbounded back reference")
  void unboundedBackReference() {
    assertTrue(Repetitions.unboundedOverAGroup("(a)\\1+"));
  }

  @ParameterizedTest
  @DisplayName("Comments mode")
  @ValueSource(strings = {
      "(?x)((x+) +) +y", "(?x)(x+x+) +y", "(?x)#[\\n(x+x+)+y", "(?x:(x+x+) +)y", "(?ix)ab"})
  void commentsMode(String regex) {
    assertTrue(Repetitions.unboundedOverAGroup(regex));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "(?:ab){1,20}", "x+(?:y){3}", "[)]+", "\\)+", "\\Q)+\\E", "\\p{L}{2,}", "[a-z&&[^)]]*",
      "(?:a)?b*", "(?i)ab", "(?-x)a b", "[(?x]+", "\\(?x"})
  void boundedOrSingleClassRepetitionPasses(String regex) {
    assertFalse(Repetitions.unboundedOverAGroup(regex));
  }
}
