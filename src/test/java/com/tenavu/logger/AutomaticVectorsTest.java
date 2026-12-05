/*
 * The contract's vectors of the automatic events (vectors/trace-points/automatic.json), from the
 * pinned commit: which operations are calls or publishes, and the kind of a flow by its source.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AutomaticVectorsTest {

  private static final Path FILE = Path.of("src/test/resources/contract/vectors/trace-points/automatic.json");

  @Test
  @DisplayName("Every case of the contract's automatic event vectors")
  void vectors() throws IOException {
    Map<String, Integer> executed = new LinkedHashMap<>();
    List<String> failures = new ArrayList<>();
    for (JsonNode vector : new ObjectMapper().readTree(FILE.toFile()).get("cases")) {
      String rule = vector.get("rule").asText();
      try {
        switch (rule) {
          case "automatic_call" -> call(vector);
          case "automatic_source" -> source(vector);
          default -> throw new AssertionError("unknown rule " + rule);
        }
      } catch (AssertionError e) {
        failures.add(vector.get("id").asText() + ": " + e.getMessage());
      }
      executed.merge(rule, 1, Integer::sum);
    }
    assertEquals(List.of(), failures);
    assertEquals(Set.of("automatic_call", "automatic_source"), executed.keySet());
  }

  private static void call(JsonNode vector) {
    String[] operation = vector.get("input").get("operation").asText().split(":", 2);
    List<String> expected = new ArrayList<>();
    vector.get("expected").get("points").forEach(point -> expected.add(point.asText()));
    assertEquals(expected, AutomaticEvents.points(operation[0], operation[1]));
  }

  private static void source(JsonNode vector) {
    String[] source = vector.get("input").get("source").asText().split(":", 2);
    String kind = vector.get("expected").get("kind").asText();
    assertEquals(kind + ".start", AutomaticEvents.start(source[0], source[1]));
    assertEquals(kind + ".end", AutomaticEvents.end(source[0], source[1]));
  }
}
