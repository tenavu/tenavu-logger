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
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
          case "outcome_category" -> outcomeCategory(vector);
          case "business_key" -> businessKey(vector);
          case "business_key_sent" -> businessKeySent(vector);
          case "business_key_received" -> businessKeyReceived(vector);
          default -> throw new AssertionError("unknown rule " + rule);
        }
      } catch (AssertionError e) {
        failures.add(vector.get("id").asText() + ": " + e.getMessage());
      }
      executed.merge(rule, 1, Integer::sum);
    }
    assertEquals(List.of(), failures);
    // Every rule of the file ran; a rule added to the contract fails here until it is run.
    assertEquals(Set.of("outcome", "query", "message", "media_type", "process_stage", "outcome_category",
        "business_key", "business_key_sent", "business_key_received"), executed.keySet());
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

  private static void outcomeCategory(JsonNode vector) {
    JsonNode input = vector.get("input");
    String point = input.get("trace_point").asText();
    String outcome = input.get("outcome").asText();
    Integer status = input.has("status") ? input.get("status").asInt() : null;
    String given = input.has("application_category") ? input.get("application_category").asText() : null;
    JsonNode expected = vector.get("expected").get("outcome_category");
    String category = expected.isNull() ? null : expected.asText();
    List<Integer> parts = new ArrayList<>();
    if (input.has("cause_statuses")) {
      input.get("cause_statuses").forEach(one -> parts.add(one.asInt()));
    }
    // And as the event carries it, the vector's outcome being the one written.
    Trace trace = new Trace(point);
    trace.status = status;
    trace.error = input.get("error").asBoolean() ? Errors.of("APP", "FAILED", "synthetic", null, null) : null;
    trace.outcome = outcome;
    trace.category = given;
    trace.failedStatuses = parts.isEmpty() ? null : parts;
    JsonNode event = trace.run();
    assertEquals(outcome, event.get("tenavu.outcome").asText());
    assertEquals(category, event.has("tenavu.outcome_category") ? event.get("tenavu.outcome_category").asText() : null);
  }

  private static Object value(JsonNode node) {
    try {
      return new ObjectMapper().treeToValue(node, Object.class);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void businessKey(JsonNode vector) {
    JsonNode input = vector.get("input").get("business_key");
    JsonNode expected = vector.get("expected").get("business_key");
    String key = expected.isNull() ? null : expected.asText();
    assertEquals(key, BusinessKey.value(value(input)));
    // As an expression typed as JSON hands it over.
    Object scalar = BusinessKey.scalar(
        new ContentReader.Source(input.toString(), "application/json", StandardCharsets.UTF_8));
    assertEquals(key, BusinessKey.value(scalar));
    // And as the File connector types a .json file.
    assertEquals(key, BusinessKey.value(BusinessKey.scalar(
        new ContentReader.Source(input.toString(), "text/json", StandardCharsets.UTF_8))));
  }

  private static void businessKeyReceived(JsonNode vector) {
    JsonNode expected = vector.get("expected").get("adopted");
    assertEquals(expected.isNull() ? null : expected.asText(),
        BusinessKey.received(value(vector.get("input").get("business_key"))));
  }

  private static void businessKeySent(JsonNode vector) {
    Object input = value(vector.get("input").get("business_key"));
    JsonNode expected = vector.get("expected").get("sent");
    TraceFunctions functions = new TraceFunctions();
    assertEquals(expected.isNull() ? Map.of() : Map.of("x-tenavu-business-key", expected.asText()),
        functions.businessHeaders(input));
    assertEquals(expected.isNull() ? Map.of() : Map.of("tenavu_business_key", expected.asText()),
        functions.businessProperties(input));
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
