/*
 * The contract's trace point vectors (vectors/trace-points/fields.json), run through the same
 * pipeline the operation uses, from the pinned commit.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TracePointVectorsTest {

  private static final Path FILE = Path.of("src/test/resources/contract/vectors/trace-points/fields.json");

  @Test
  @DisplayName("Every case of the contract's trace point vectors")
  void vectors() throws IOException {
    JsonNode file = new ObjectMapper().readTree(FILE.toFile());
    Map<String, Integer> executed = new LinkedHashMap<>();
    List<String> failures = new ArrayList<>();
    for (JsonNode vector : file.get("cases")) {
      String rule = vector.get("rule").asText();
      try {
        switch (rule) {
          case "outcome" -> outcome(vector);
          case "query" -> query(vector);
          case "message" -> message(vector);
          case "media_type" -> mediaType(vector);
          case "process_stage" -> processStage(vector);
          default -> throw new AssertionError("unknown rule " + rule);
        }
      } catch (AssertionError e) {
        failures.add(vector.get("id").asText() + ": " + e.getMessage());
      }
      executed.merge(rule, 1, Integer::sum);
    }
    assertEquals(List.of(), failures);
    // The five rules of the file ran; a rule added to the contract fails here until it is run.
    assertEquals(List.of("outcome", "query", "message", "media_type", "process_stage"), List.copyOf(executed.keySet()));
    assertTrue(executed.values().stream().allMatch(count -> count > 0));
  }

  private static void outcome(JsonNode vector) {
    JsonNode input = vector.get("input");
    Trace trace = new Trace(input.get("trace_point").asText());
    trace.status = input.has("status") ? input.get("status").asInt() : null;
    trace.error = input.get("error").asBoolean() ? Errors.of("APP", "FAILED", "synthetic", null, null) : null;
    trace.outcome = input.has("application_outcome") ? input.get("application_outcome").asText() : null;
    assertEquals(vector.get("expected").get("outcome").asText(), trace.run().get("tenavu.outcome").asText());
  }

  private static void query(JsonNode vector) {
    String query = vector.get("input").get("query").asText();
    JsonNode expected = vector.get("expected");
    TracePointFields.Query redacted = TracePointFields.redact(query);
    assertEquals(expected.get("query").asText(), redacted.text());
    assertEquals(expected.get("masked").asBoolean(), redacted.masked());
    // And as the event carries it: at DEBUG, with url.query in masked_fields when a value was replaced.
    Trace trace = new Trace("server.start").at(Severity.DEBUG);
    trace.messageAttributes = new Attributes.Http("GET", "/x", query);
    JsonNode event = trace.run();
    assertEquals(expected.get("query").asText(), event.get("url.query").asText());
    boolean listed = event.has("tenavu.masked_fields") && event.get("tenavu.masked_fields").toString().contains("url.query");
    assertEquals(expected.get("masked").asBoolean(), listed);
  }

  private static void message(JsonNode vector) {
    Trace trace = new Trace("error").at(Severity.ERROR);
    trace.error = Errors.of("APP", "FAILED", vector.get("input").get("message").asText(), null, null);
    assertEquals(vector.get("expected").get("message").asText(),
        trace.run().get("exception.message").asText());
  }

  private static void mediaType(JsonNode vector) {
    String raw = vector.get("input").get("media_type").asText();
    JsonNode expected = vector.get("expected").get("media_type");
    String actual = TracePointFields.mediaType(raw);
    assertEquals(expected.isNull() ? null : expected.asText(), actual);
    Trace trace = new Trace("server.end").held(1, raw);
    JsonNode event = trace.run();
    assertEquals(expected.isNull(), !event.has("tenavu.media_type"));
    assertFalse(expected.isNull() && actual != null);
  }

  /** The inputs are already after the data policy: the normaliser is called directly; null is "left out". */
  private static void processStage(JsonNode vector) {
    JsonNode expected = vector.get("expected").get("process_stage");
    assertEquals(expected.isNull() ? null : expected.asText(),
        LogEvent.processStage(vector.get("input").get("process_stage").asText()));
  }
}
