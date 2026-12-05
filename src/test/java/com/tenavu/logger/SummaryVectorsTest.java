/*
 * The contract's summary vectors (vectors/trace-points/summary.json), from the pinned commit, run
 * on the record the operations fill, the reading of an error object and the size steps the event
 * builder takes. The masking vectors of the summary run with the others (policy/ContractVectorsTest).
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.core.type.TypeReference;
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
import org.mule.runtime.api.message.Error;
import org.mule.runtime.api.message.ErrorType;
import org.mule.runtime.api.message.Message;

class SummaryVectorsTest {

  private static final Path FILE = Path.of("src/test/resources/contract/vectors/trace-points/summary.json");
  private static final ObjectMapper JSON = new ObjectMapper();

  @Test
  @DisplayName("Every case of the contract's summary vectors")
  void vectors() throws IOException {
    Map<String, Integer> executed = new LinkedHashMap<>();
    List<String> failures = new ArrayList<>();
    JsonNode cases = JSON.readTree(FILE.toFile()).get("cases");
    for (JsonNode vector : cases) {
      String rule = vector.get("rule").asText();
      Map<String, Object> actual = switch (rule) {
        case "summary" -> built(vector.get("input").get("recorded"));
        case "summary_size" -> dropped(vector.get("input"));
        default -> throw new AssertionError("unknown rule " + rule);
      };
      JsonNode expected = vector.get("expected").get("summary");
      // Through text, so that a number's Java type does not count.
      JsonNode written = JSON.readTree(JSON.writeValueAsString(actual));
      if (!expected.equals(written)) {
        failures.add(vector.get("id").asText() + ": expected " + expected + " but was " + written);
      }
      executed.merge(rule, 1, Integer::sum);
    }
    assertEquals(List.of(), failures);
    assertEquals(Set.of("summary", "summary_size"), executed.keySet());
    assertEquals(cases.size(), executed.values().stream().mapToInt(Integer::intValue).sum());
  }

  /** An execution with a start that records what the case says, and its end. */
  private static Map<String, Object> built(JsonNode recorded) {
    Warnings sink = (field, rule, message) -> {
      throw new AssertionError(message);
    };
    FlowStarts starts = new FlowStarts(System::nanoTime);
    starts.start("e", sink);
    recorded.path("stages").forEach(stage -> starts.stage("e", stage.asText(), sink));
    recorded.path("calls").forEach(call -> starts.call("e", map(call), sink));
    Map<String, TracePointFields.Place> places = new LinkedHashMap<>();
    Object error = recorded.has("error") ? error(recorded.get("error"), places) : null;
    return Summary.of(starts.take("e").summary(), error, places::get);
  }

  private static Map<String, Object> dropped(JsonNode input) {
    Map<String, Object> summary = map(input.get("summary"));
    for (int step = 1; step <= input.get("drops").asInt() && summary != null; step++) {
      summary = Summary.drop(summary, step);
    }
    return summary;
  }

  private static Map<String, Object> map(JsonNode node) {
    return JSON.convertValue(node, new TypeReference<LinkedHashMap<String, Object>>() {
    });
  }

  /** The error object of a case: its location is what the place of its failing component gives. */
  private static Error error(JsonNode node, Map<String, TracePointFields.Place> places) {
    String component = "component-" + places.size();
    places.put(component, new TracePointFields.Place(text(node, "code.file.path"),
        node.has("code.line.number") ? node.get("code.line.number").asInt() : null,
        text(node, "tenavu.component.path")));
    String[] type = node.has("error.type") ? node.get("error.type").asText().split(":", 2) : null;
    List<Error> children = new ArrayList<>();
    node.path("children").forEach(child -> children.add(error(child, places)));
    String description = text(node, "description");
    return new Error() {
      private static final long serialVersionUID = 1L;

      @Override
      public String getDescription() {
        return description;
      }

      @Override
      public String getDetailedDescription() {
        return description;
      }

      @Override
      public String getFailingComponent() {
        return component + " @ app:orders.xml:1";
      }

      @Override
      public ErrorType getErrorType() {
        return type == null ? null : Errors.of(type[0], type[1], null, null, null).getErrorType();
      }

      @Override
      public Throwable getCause() {
        return null;
      }

      @Override
      public Message getErrorMessage() {
        return null;
      }

      @Override
      public List<Error> getChildErrors() {
        return children;
      }
    };
  }

  private static String text(JsonNode node, String key) {
    return node.has(key) ? node.get(key).asText() : null;
  }
}
