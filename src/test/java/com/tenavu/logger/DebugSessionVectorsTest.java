/*
 * The contract's debug-session vectors (vectors/trace-points/debug-session.json), from the pinned
 * commit, run on the validation of the properties, the match, whether an original has an extra
 * line, the cap of lines for each value and the parameter that allows the payload of an automatic
 * client.start. The schema's rules for the extra line run with the others (SchemaIT, EventSchema).
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.event.Level;

class DebugSessionVectorsTest {

  private static final Path FILE = Path.of("src/test/resources/contract/vectors/trace-points/debug-session.json");
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Warnings SINK = (field, rule, message) -> { };

  @Test
  @DisplayName("Every case of the contract's debug-session vectors")
  void vectors() throws IOException {
    Map<String, Integer> executed = new LinkedHashMap<>();
    List<String> failures = new ArrayList<>();
    JsonNode cases = JSON.readTree(FILE.toFile()).get("cases");
    for (JsonNode vector : cases) {
      String rule = vector.get("rule").asText();
      JsonNode input = vector.get("input");
      JsonNode expected = vector.get("expected");
      JsonNode actual = switch (rule) {
        case "debug_properties" -> properties(input);
        case "debug_match" -> match(input);
        case "debug_line" -> line(input.get("debug_original"));
        case "debug_cap" -> cap(input);
        case "debug_client_start_payload" -> payload(input);
        default -> throw new AssertionError("unknown rule " + rule);
      };
      if (!expected.equals(actual)) {
        failures.add(vector.get("id").asText() + ": expected " + expected + " but was " + actual);
      }
      executed.merge(rule, 1, Integer::sum);
    }
    assertEquals(List.of(), failures);
    assertEquals(Set.of("debug_properties", "debug_match", "debug_line", "debug_cap", "debug_client_start_payload"),
        executed.keySet());
    assertEquals(cases.size(), executed.values().stream().mapToInt(Integer::intValue).sum());
  }

  private static JsonNode properties(JsonNode input) {
    Map<String, String> properties = new LinkedHashMap<>();
    input.get("debug_properties").fields().forEachRemaining(entry -> properties.put(entry.getKey(),
        entry.getValue().asText()));
    Instant now = Instant.parse(input.get("now").asText());
    DebugSession.Config config;
    try {
      config = DebugSession.parse(name -> Optional.ofNullable(properties.get(name)), now);
    } catch (IllegalArgumentException e) {
      // The message names a property and never a value.
      properties.entrySet().stream().filter(entry -> !entry.getKey().equals(DebugSession.UNTIL))
          .flatMap(entry -> List.of(entry.getValue().split(",")).stream()).map(String::strip)
          .filter(value -> value.length() > 1)
          .forEach(value -> assertEquals(false, e.getMessage().contains(value), e.getMessage()));
      return JSON.createObjectNode().put("stops", true);
    }
    var values = JSON.createObjectNode();
    values.set("client_ids", JSON.valueToTree(config.clientIds()));
    values.set("business_keys", JSON.valueToTree(config.businessKeys()));
    values.set("correlation_ids", JSON.valueToTree(config.correlationIds()));
    var result = JSON.createObjectNode().put("stops", false).put("on", config.on()).put("warning", config.past());
    result.set("values", values);
    return result;
  }

  /** A session over the case's values, ready to write, and the marks the event carries. */
  private static DebugSession over(JsonNode values) {
    Map<String, String> properties = new LinkedHashMap<>();
    properties.put(DebugSession.UNTIL, "2026-12-06T13:00:00Z");
    properties.put(DebugSession.CLIENT_IDS, String.join(",", texts(values.get("client_ids"))));
    properties.put(DebugSession.BUSINESS_KEYS, String.join(",", texts(values.get("business_keys"))));
    properties.put(DebugSession.CORRELATION_IDS, String.join(",", texts(values.get("correlation_ids"))));
    DebugSession session = new DebugSession(() -> Instant.parse("2026-12-06T12:00:00Z"), note -> { });
    session.configure(DebugSession.parse(name -> Optional.ofNullable(properties.get(name)),
        Instant.parse("2026-12-06T12:00:00Z")), new RecordingLogger(true));
    return session;
  }

  private static List<String> texts(JsonNode array) {
    List<String> texts = new ArrayList<>();
    if (array != null) {
      array.forEach(node -> texts.add(node.asText()));
    }
    return texts;
  }

  private static JsonNode match(JsonNode input) {
    DebugSession session = over(input.get("debug_values"));
    JsonNode event = input.get("debug_event");
    BusinessKeys marks = new BusinessKeys();
    if (event.hasNonNull("client_id")) {
      marks.mark("e", event.get("client_id").asText(), SINK);
    }
    DebugSession.Match match = session.match(event.get("correlation_id").asText(),
        event.hasNonNull("business_key") ? event.get("business_key").asText() : null, marks, "e");
    return JSON.createObjectNode().set("matches",
        JSON.valueToTree(match == null ? List.of() : session.kindsOf(match)));
  }

  private static JsonNode line(JsonNode original) {
    return JSON.createObjectNode().put("line", DebugSession.line(Severity.valueOf(original.get("severity").asText()),
        original.get("written").asBoolean(), original.get("adds").size() > 0));
  }

  /**
   * The case names its values a and b: the first is a business key and the second a correlation id
   * of one session, so that an event can match both, and the counts are set before the line.
   */
  private static JsonNode cap(JsonNode input) {
    List<String> names = new ArrayList<>();
    input.get("debug_counts").fieldNames().forEachRemaining(names::add);
    Map<String, String> properties = new LinkedHashMap<>();
    properties.put(DebugSession.UNTIL, "2026-12-06T13:00:00Z");
    properties.put(DebugSession.BUSINESS_KEYS, names.get(0));
    properties.put(DebugSession.CORRELATION_IDS, names.size() > 1 ? names.get(1) : "");
    DebugSession session = new DebugSession(() -> Instant.parse("2026-12-06T12:00:00Z"), note -> { });
    session.configure(DebugSession.parse(name -> Optional.ofNullable(properties.get(name)),
        Instant.parse("2026-12-06T12:00:00Z")), new RecordingLogger(true));
    input.get("debug_counts").fields().forEachRemaining(entry -> session.preset(entry.getKey(),
        entry.getValue().asInt()));
    List<String> matched = texts(input.get("debug_matched"));
    DebugSession.Match match = session.match(names.size() > 1 && matched.contains(names.get(1)) ? names.get(1) : null,
        matched.contains(names.get(0)) ? names.get(0) : null, new BusinessKeys(), "e");
    assertNotNull(match);
    // In the case's order, not the order the kinds are matched in.
    List<String> stopped = new ArrayList<>(session.stoppedOf(match));
    stopped.sort(java.util.Comparator.comparingInt(names::indexOf));
    DebugSession.Ticket ticket = session.ask(match);
    boolean written = ticket != null && ticket.commit();
    var counts = JSON.createObjectNode();
    names.forEach(name -> counts.put(name, session.lines(name)));
    var result = JSON.createObjectNode().put("written", written);
    result.set("counts", counts);
    result.set("stopped", JSON.valueToTree(stopped));
    return result;
  }

  private static JsonNode payload(JsonNode input) {
    String[] operation = input.get("operation").asText().split(":", 2);
    String written = input.has("parameter") ? input.get("parameter").asText() : null;
    return JSON.createObjectNode().put("payload", AutomaticEvents.sendsPayload(operation[0], operation[1], written));
  }

  @Test
  @DisplayName("The level of the extra line is DEBUG")
  void level() {
    RecordingLogger logger = new RecordingLogger(true);
    DebugSession session = new DebugSession(() -> Instant.parse("2026-12-06T12:00:00Z"), note -> { });
    session.configure(DebugSession.parse(name -> Optional.ofNullable(Map.of(DebugSession.UNTIL,
        "2026-12-06T13:00:00Z", DebugSession.CORRELATION_IDS, "c").get(name)), Instant.parse("2026-12-06T12:00:00Z")),
        logger);
    session.emit(session.ask(session.match("c", null, new BusinessKeys(), "e")), new LogEvent.Built(Map.of(), "{}"),
        SINK);
    assertEquals(List.of(Level.DEBUG), logger.levels);
  }
}
