/*
 * The contract's trace context vectors (vectors/trace-points/trace-context.json), run through
 * the parser the operations use, from the pinned commit.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TraceContextVectorsTest {

  private static final Path FILE =
      Path.of("src/test/resources/contract/vectors/trace-points/trace-context.json");

  @Test
  @DisplayName("Every case of the contract's trace context vectors")
  void vectors() throws IOException {
    JsonNode file = new ObjectMapper().readTree(FILE.toFile());
    assertFalse(file.get("cases").isEmpty());
    List<String> failures = new ArrayList<>();
    for (JsonNode vector : file.get("cases")) {
      String rule = vector.get("rule").asText();
      if (!rule.equals("trace_context")) {
        throw new AssertionError("unknown rule " + rule);
      }
      JsonNode traceparent = vector.get("input").get("traceparent");
      TraceContext got = TraceContext.parse(traceparent.isNull() ? null : traceparent.asText());
      JsonNode expected = vector.get("expected");
      TraceContext want = new TraceContext(text(expected, "trace_id"), text(expected, "span_id"));
      if (!want.equals(got)) {
        failures.add(vector.get("id").asText() + ": expected " + want + " but was " + got);
      }
    }
    assertEquals(List.of(), failures);
  }

  private static String text(JsonNode node, String name) {
    return node.get(name).isNull() ? null : node.get(name).asText();
  }
}
