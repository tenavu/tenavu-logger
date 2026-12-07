/*
 * What a start takes as the business key and what an end says about who has to act. Each test is
 * named after a scenario of the business-trail spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TracePointFieldsTest {

  private static final String HEADER = "X-Tenavu-Business-Key";

  private final List<String> warnings = new ArrayList<>();
  private final Warnings sink = (field, rule, message) -> warnings.add(field + "|" + rule + "|" + message);
  private final BusinessKeys keys = new BusinessKeys();
  private final TracePointFields context = new TracePointFields(new ContextReader());

  private static ContentReader.Source given(Object value) {
    return value == null ? null : new ContentReader.Source(value, "application/java", StandardCharsets.UTF_8);
  }

  private static Attributes.Http request(String... values) {
    Attributes.Http http = new Attributes.Http("GET", "/x", null);
    return values.length == 0 ? http : http.header(HEADER, values);
  }

  private static Attributes.Jms message(Map<String, Object> user) {
    return new Attributes.Jms("orders", "ID:1", false, 1, user);
  }

  private String start(String eventId, Object key, Object attributes) {
    return start(eventId, "server.start", key, attributes, true);
  }

  private String start(String eventId, String point, Object key, Object attributes, boolean adopt) {
    return context.trail(eventId, point, given(key), attributes, adopt, keys, Trace.POLICY, sink).businessKey();
  }

  @Test
  @DisplayName("Own value wins, or the received one")
  void ownValueWinsOrTheReceivedOne() {
    assertEquals("B", start("e-1", "B", request("A")));
    assertTrue(warnings.isEmpty(), warnings.toString());
    assertEquals("A", start("e-2", Map.of("id", 1), request("A")));
    assertEquals(List.of("businessKey|value"), rules());
    assertEquals("A", start("e-3", null, request(" A ")));
    // The same for a consumed message, from its user property only.
    assertEquals("ORD-1", start("e-4", "consumer.start", null, message(Map.of("tenavu_business_key", "ORD-1")), true));
    assertEquals("1042", start("e-5", "consumer.start", null, message(Map.of("tenavu_business_key", 1042)), true));
    // Neither point reads the other's.
    assertNull(start("e-6", "server.start", null, message(Map.of("tenavu_business_key", "ORD-1")), true));
    assertNull(start("e-7", "consumer.start", null, request("A"), true));
    assertNull(start("e-8", "consumer.start", null, new Attributes.Vm(), true));
    assertNull(start("e-9", "server.start", null, null, true));
  }

  @Test
  @DisplayName("Key already held")
  void keyAlreadyHeld() {
    assertEquals("ORD-1", start("e", "ORD-1", request()));
    // A referenced flow runs under a child of the event.
    assertEquals("ORD-1", start("e_12", null, request("X")));
    assertEquals("ORD-1", keys.find("e"));
    assertEquals("ORD-1", keys.find("e_12"));
    // Its own key replaces only what is held under its own id.
    assertEquals("ORD-2", start("e_12", "ORD-2", request("X")));
    assertEquals("ORD-1", keys.find("e"));
    // A second start of the same event with a usable key replaces it.
    assertEquals("ORD-3", start("e", "ORD-3", request()));
    assertEquals("ORD-3", keys.find("e"));
  }

  @Test
  @DisplayName("Second start without a key")
  void secondStartWithoutAKey() {
    assertEquals("ORD-1", start("e", "ORD-1", request()));
    // No key, one the value rule leaves out, one the data policy would change: none removes it.
    for (Object unusable : new Object[] {null, Map.of("id", 1), "4111111111111111"}) {
      TracePointFields.Trail second =
          context.trail("e", "server.start", given(unusable), request("X"), true, keys, Trace.POLICY, sink);
      assertEquals("ORD-1", second.businessKey(), String.valueOf(unusable));
      assertFalse(second.masked());
      assertEquals("ORD-1", keys.find("e"));
    }
    assertEquals("ORD-1", start("e", "consumer.start", null, message(Map.of()), true));
    // An adopted key stays too.
    assertEquals("A", start("f", null, request("A")));
    assertEquals("A", start("f", null, request("B")));
  }

  @Test
  @DisplayName("Second start without a key: a key the data policy would change is said once, without it")
  void policyRefusesWhileHeld() {
    assertNull(start("f", "4111111111111111", request()));
    assertTrue(warnings.isEmpty(), warnings.toString());
    assertEquals("ORD-1", start("e", "ORD-1", request()));
    assertEquals("ORD-1", start("e", "4111111111111111", request()));
    assertEquals(List.of("businessKey|policy"), rules());
    assertFalse(warnings.get(0).contains("4111"), warnings.get(0));
  }

  @Test
  @DisplayName("Unusable key: a value that cannot be read never fails the flow")
  void valueThatThrows() {
    Number number = new Number() {
      private static final long serialVersionUID = 1L;

      @Override
      public int intValue() {
        return 0;
      }

      @Override
      public long longValue() {
        return 0;
      }

      @Override
      public float floatValue() {
        return 0;
      }

      @Override
      public double doubleValue() {
        return 0;
      }

      @Override
      public String toString() {
        throw new IllegalStateException("synthetic secret-value");
      }
    };
    CharSequence text = new CharSequence() {
      @Override
      public int length() {
        return 1;
      }

      @Override
      public char charAt(int index) {
        return 'a';
      }

      @Override
      public CharSequence subSequence(int start, int end) {
        return this;
      }

      @Override
      public String toString() {
        throw new StackOverflowError("synthetic secret-value");
      }
    };
    assertNull(start("e", number, request()));
    assertNull(start("e", text, request()));
    assertEquals("ORD-1", start("e", "ORD-1", request()));
    assertEquals("ORD-1", start("e", number, request()));
    assertEquals("ORD-1", start("e", text, request()));
    assertTrue(warnings.stream().allMatch(w -> w.startsWith("businessKey|failed|")), warnings.toString());
    assertTrue(warnings.get(0).contains("java.lang.IllegalStateException"), warnings.get(0));
    assertTrue(warnings.stream().noneMatch(w -> w.contains("secret-value")), warnings.toString());
  }

  @Test
  @DisplayName("Not adoptable")
  void notAdoptable() {
    assertNull(start("e-1", null, request("k".repeat(5000))));
    assertNull(start("e-2", null, request("A", "B")));
    assertNull(start("e-3", "consumer.start", null, message(Map.of("tenavu_business_key", Map.of("id", 1))), true));
    assertEquals(List.of("tenavu.business.key|received", "tenavu.business.key|twice",
        "tenavu.business.key|received"), rules());
    assertTrue(warnings.stream().noneMatch(w -> w.contains("kkkk")), warnings.toString());
    // A received value the data policy would change is neither held nor written.
    TracePointFields.Trail card =
        context.trail("e-4", "server.start", null, request("4111111111111111"), true, keys, Trace.POLICY, sink);
    assertNull(card.businessKey());
    assertTrue(card.masked());
    assertEquals(0, keys.size());
    // Attributes that cannot be read leave no key and never fail.
    assertNull(start("e-5", null, new Attributes.Throwing()));
  }

  @Test
  @DisplayName("A received key holding a comma is not adopted")
  void foldedKey() {
    // An intermediary folded a repeated header into one line (RFC 9110), or a broker joined values.
    assertNull(start("e-6", null, request("A-1, B-2")));
    assertNull(start("e-7", "consumer.start", null, message(Map.of("tenavu_business_key", "A-1,B-2")), true));
    assertEquals(List.of("tenavu.business.key|received", "tenavu.business.key|received"), rules());
    // The application's own value may hold a comma.
    assertEquals("A,B", start("e-8", "A,B", request("C-3")));
  }

  @Test
  @DisplayName("Experience layer")
  void experienceLayer() {
    // Adopting off, as Settings gives it by default on the experience layer (SettingsTest).
    assertNull(start("e-1", "server.start", null, request("ORD-1"), false));
    assertNull(start("e-2", "consumer.start", null, message(Map.of("tenavu_business_key", "ORD-1")), false));
    assertEquals("ORD-1", start("e-3", "server.start", null, request("ORD-1"), true));
    // The application's own key needs no adopting.
    assertEquals("B", start("e-4", "server.start", "B", request("ORD-1"), false));
  }

  @Test
  @DisplayName("Rejected request and timeout")
  void rejectedRequestAndTimeout() {
    assertEquals("business", end(422, false, null).get("tenavu.outcome_category").asText());
    assertEquals("technical", end(504, true, null).get("tenavu.outcome_category").asText());
    // No usable status: a failure is technical.
    assertEquals("technical", end(null, true, null).get("tenavu.outcome_category").asText());
    Trace consumer = new Trace("consumer.end");
    consumer.error = Errors.of("APP", "FAILED", "synthetic", null, null);
    assertEquals("technical", consumer.run().get("tenavu.outcome_category").asText());
  }

  @Test
  @DisplayName("Success")
  void success() {
    assertFalse(end(200, false, "business").has("tenavu.outcome_category"));
    // Only an end has a category, even with an outcome of the application's own.
    for (String point : List.of("server.start", "consumer.start", "internal", "error")) {
      Trace trace = new Trace(point);
      trace.outcome = "failure";
      assertFalse(trace.run().has("tenavu.outcome_category"), point);
    }
  }

  @Test
  @DisplayName("Wrong category")
  void wrongCategory() {
    Trace trace = new Trace("server.end");
    trace.status = 500;
    trace.category = "timeout";
    assertEquals("technical", trace.run().get("tenavu.outcome_category").asText());
    assertEquals(1, trace.warnings.size(), trace.warnings.toString());
    assertTrue(trace.warnings.get(0).startsWith("outcomeCategory|value|"));
    assertFalse(trace.warnings.get(0).contains("timeout"));
    for (String point : new String[] {"internal", "server.start", null}) {
      Trace other = new Trace(point);
      other.category = "business";
      assertFalse(other.run().has("tenavu.outcome_category"), point);
      assertTrue(other.warnings.get(0).startsWith("outcomeCategory|point|"), other.warnings.toString());
    }
    Trace attribute = new Trace("server.end");
    attribute.status = 500;
    Map<String, Object> attributes = new LinkedHashMap<>();
    attributes.put("tenavu.outcome_category", "business");
    attribute.attributes = attributes;
    assertEquals("technical", attribute.run().get("tenavu.outcome_category").asText());
  }

  private static JsonNode end(Integer status, boolean error, String category) {
    Trace trace = new Trace("server.end");
    trace.status = status;
    trace.error = error ? Errors.of("APP", "FAILED", "synthetic", null, null) : null;
    trace.category = category;
    return trace.run();
  }

  private List<String> rules() {
    return warnings.stream().map(w -> w.substring(0, w.indexOf('|', w.indexOf('|') + 1))).toList();
  }

  private static JsonNode end(String outcome, Object status, Object failedStatuses, String category, Trace trace) {
    trace.outcome = outcome;
    trace.status = status;
    trace.failedStatuses = failedStatuses;
    trace.category = category;
    return trace.run();
  }

  private static String category(JsonNode event) {
    return event.has("tenavu.outcome_category") ? event.get("tenavu.outcome_category").asText() : null;
  }

  @Test
  @DisplayName("Partial")
  void partial() {
    assertEquals("technical", category(end("partial", 200, List.of(503), null, new Trace("server.end"))));
    assertEquals("business", category(end("partial", 200, List.of(503), "business", new Trace("server.end"))));
    assertEquals("technical", category(end("partial", null, List.of(429), null, new Trace("consumer.end"))));
  }

  @Test
  @DisplayName("Technical part")
  void technicalPart() {
    Trace trace = new Trace("server.end");
    assertEquals("technical", category(end("partial", 200, List.of(404, 503), null, trace)));
    assertTrue(trace.warnings.isEmpty(), trace.warnings.toString());
  }

  @Test
  @DisplayName("Business parts or none")
  void businessPartsOrNone() {
    for (Object statuses : new Object[] {List.of(404, "409", 700), 503}) {
      Trace trace = new Trace("server.end");
      assertEquals("business", category(end("partial", 200, statuses, null, trace)));
      assertEquals(1, trace.warnings.size(), trace.warnings.toString());
      assertTrue(trace.warnings.get(0).startsWith("failedStatuses|"));
      assertFalse(trace.warnings.get(0).contains("700"));
    }
    // "409" is a status; and only a partial end reads them.
    Trace text = new Trace("server.end");
    assertEquals("technical", category(end("partial", 200, List.of("503"), null, text)));
    assertTrue(text.warnings.isEmpty());
    Trace failure = new Trace("server.end");
    end("failure", 422, "oops", null, failure);
    assertTrue(failure.warnings.isEmpty());
  }
}
