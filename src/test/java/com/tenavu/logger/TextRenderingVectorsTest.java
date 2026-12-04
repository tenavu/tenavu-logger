/*
 * The contract's rendering vectors (vectors/rendering/text.json), from the pinned commit: each
 * event is valid against the schema and renders as the lines the contract gives.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TextRenderingVectorsTest {

  private static final Path FILE = Path.of("src/test/resources/contract/vectors/rendering/text.json");
  private static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);

  @Test
  @DisplayName("Every case of the contract's rendering vectors")
  @SuppressWarnings("unchecked")
  void vectors() throws IOException {
    JsonNode file = JSON.readTree(FILE.toFile());
    List<String> failures = new ArrayList<>();
    int cases = 0;
    for (JsonNode vector : file.get("cases")) {
      cases++;
      JsonNode input = vector.get("input");
      EventSchema.valid(input.get("event").toString());
      Map<String, Object> event = JSON.treeToValue(input.get("event"), Map.class);
      String message = TextRenderer.render(event, input.get("debug").asBoolean());
      List<String> expected = new ArrayList<>();
      vector.get("expected").get("lines").forEach(line -> expected.add(line.asText()));
      if (!expected.equals(List.of(message.split("\n", -1)))) {
        failures.add(vector.get("id").asText() + ": expected " + expected + " but was " + message);
      }
    }
    assertEquals(List.of(), failures);
    assertFalse(cases == 0);
  }
}
