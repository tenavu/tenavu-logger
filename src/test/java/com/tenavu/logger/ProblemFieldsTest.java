/*
 * The problem an "error" event is given. Each test is named after a scenario of the
 * trace-point-context and log-operation specs; every event is checked against the pinned schema.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.runtime.api.streaming.bytes.CursorStream;
import org.mule.runtime.api.streaming.bytes.CursorStreamProvider;

class ProblemFieldsTest {

  private static final String CAUSE =
      "{\"type\":\"urn:tenavu:problem:timeout\",\"title\":\"Timeout\",\"status\":504}";
  private static final String BODY = "{\"type\":\"urn:tenavu:problem:composite\",\"title\":\"Failed\","
      + "\"status\":502,\"code\":\"ORD-9\",\"origin\":\"orders-api\",\"causes\":["
      + "{\"type\":\"urn:tenavu:problem:a\",\"title\":\"A\",\"status\":500,"
      + "\"detail\":\"ask ana@example.com\",\"route\":0}," + CAUSE + "],\"causes_omitted\":3}";

  private static ContentReader.Source source(Object value, String mediaType) {
    return new ContentReader.Source(value, mediaType, StandardCharsets.UTF_8);
  }

  private static Trace trace(Object problem) {
    Trace trace = new Trace("error");
    trace.problem = problem == null ? null : source(problem, "application/java");
    return trace;
  }

  private static List<String> problemFields(JsonNode event) {
    List<String> names = new ArrayList<>();
    event.fieldNames().forEachRemaining(name -> {
      if (name.startsWith("tenavu.problem.")) {
        names.add(name);
      }
    });
    Collections.sort(names);
    return names;
  }

  @Test
  @DisplayName("Composite problem")
  void compositeProblem() {
    Trace trace = trace(BODY);
    JsonNode event = trace.run();
    assertEquals("urn:tenavu:problem:composite", event.get("tenavu.problem.type").asText());
    assertEquals("ORD-9", event.get("tenavu.problem.code").asText());
    assertEquals("orders-api", event.get("tenavu.problem.origin").asText());
    JsonNode causes = event.get("tenavu.problem.causes");
    assertEquals(2, causes.size());
    assertEquals("urn:tenavu:problem:a", causes.get(0).get("type").asText());
    assertEquals(500, causes.get(0).get("status").asInt());
    assertEquals(0, causes.get(0).get("route").asInt());
    assertEquals(3, event.get("tenavu.problem.causes_omitted").asInt());
    assertFalse(trace.line.contains("ana@example.com"), trace.line);
    assertTrue(event.get("tenavu.masked_fields").toString().contains("tenavu.problem.causes"));
    assertTrue(trace.warnings.isEmpty(), trace.warnings.toString());
  }

  @Test
  @DisplayName("Cause of a composite response")
  void causeOfACompositeResponse() {
    Trace trace = trace("{\"causes\":[{\"type\":\"urn:tenavu:problem:a\",\"title\":\"A\",\"status\":400,"
        + "\"referenceId\":\"newContact\",\"upstreamCode\":\"PROCESSING_HALTED\"}]}");
    JsonNode cause = trace.run().get("tenavu.problem.causes").get(0);
    assertEquals("newContact", cause.get("referenceId").asText());
    assertEquals("PROCESSING_HALTED", cause.get("upstreamCode").asText());
    assertTrue(trace.warnings.isEmpty(), trace.warnings.toString());
  }

  @Test
  @DisplayName("Upstream code a detector would change")
  void upstreamCodeADetectorWouldChange() {
    // A card number (floor) and an IBAN (neutral detector): the code pattern lets both through.
    for (String code : List.of("4111111111111111", "GB82WEST12345698765432")) {
      Trace trace = trace("{\"causes\":[{\"type\":\"urn:tenavu:problem:a\",\"title\":\"A\",\"status\":400,"
          + "\"referenceId\":\"r1\",\"upstreamCode\":\"" + code + "\",\"detail\":\"ask ana@example.com\"}]}");
      JsonNode event = trace.run();
      JsonNode cause = event.get("tenavu.problem.causes").get(0);
      assertFalse(cause.has("upstreamCode"), code);
      assertEquals("r1", cause.get("referenceId").asText());
      assertFalse(trace.line.contains(code), trace.line);
      assertTrue(trace.warnings.isEmpty(), trace.warnings.toString());
    }
    // Without anything else to mask, the left-out code records no path.
    Trace alone = trace("{\"causes\":[{\"type\":\"urn:tenavu:problem:a\",\"title\":\"A\",\"status\":400,"
        + "\"upstreamCode\":\"4111111111111111\"}]}");
    JsonNode event = alone.run();
    assertFalse(event.get("tenavu.problem.causes").get(0).has("upstreamCode"));
    assertFalse(event.has("tenavu.masked_fields"), event.toString());
  }

  @Test
  @DisplayName("Members of a cause the schema rejects")
  void membersOfACauseTheSchemaRejects() {
    String head = "{\"causes\":[{\"type\":\"urn:tenavu:problem:a\",\"title\":\"A\",\"status\":400,";
    for (String bad : List.of("\"referenceId\":\"\"", "\"referenceId\":7", "\"upstreamCode\":\"NOT A CODE\"",
        "\"upstreamCode\":\"" + "A".repeat(81) + "\"", "\"upstreamCode\":12", "\"upstreamCode\":\"\"")) {
      Trace trace = trace(head + bad + "}]}");
      assertEquals(List.of(), problemFields(trace.run()), bad);
      assertEquals(1, trace.warnings.size(), trace.warnings.toString());
      assertFalse(trace.warnings.toString().contains("NOT A CODE"), trace.warnings.toString());
    }
    // 80 characters is the longest code the schema takes.
    Trace longest = trace(head + "\"upstreamCode\":\"" + "A".repeat(80) + "\"}]}");
    assertEquals(80, longest.run().get("tenavu.problem.causes").get(0).get("upstreamCode").asText().length());
  }

  @Test
  @DisplayName("Not a problem")
  void notAProblem() {
    Trace oops = trace("oops");
    assertEquals(List.of(), problemFields(oops.run()));
    assertEquals(1, oops.warnings.size(), oops.warnings.toString());
    assertFalse(oops.warnings.toString().contains("oops"));

    Trace many = trace("{\"type\":\"urn:x:y\",\"causes_omitted\":1,\"causes\":["
        + String.join(",", Collections.nCopies(21, CAUSE)) + "]}");
    assertEquals(List.of("tenavu.problem.type"), problemFields(many.run()));
    assertEquals(1, many.warnings.size(), many.warnings.toString());
    assertFalse(many.warnings.toString().contains("Timeout"));

    Trace members = trace(Map.of("type", 7, "code", "", "origin", List.of("secret-value"), "status", "502"));
    assertEquals(List.of(), problemFields(members.run()));
    assertEquals(4, members.warnings.size(), members.warnings.toString());
    assertFalse(members.warnings.toString().contains("secret-value"));
    // A cause the schema rejects takes the whole list with it.
    Trace extra = trace("{\"causes\":[" + CAUSE + ",{\"title\":\"no type\"}]}");
    assertEquals(List.of(), problemFields(extra.run()));
  }

  @Test
  @DisplayName("Another trace point")
  void anotherTracePoint() {
    Trace trace = new Trace("internal");
    trace.problem = source(BODY, "application/java");
    JsonNode event = trace.run();
    assertEquals(List.of(), problemFields(event));
    assertEquals("INFO", event.get("severity_text").asText());
    assertEquals(1, trace.warnings.size(), trace.warnings.toString());
    assertTrue(trace.warnings.get(0).startsWith("problem|"));
  }

  /** A repeatable stream, as a variable holds a JSON body. */
  private static CursorStreamProvider provider(byte[] bytes) {
    return (CursorStreamProvider) java.lang.reflect.Proxy.newProxyInstance(
        ProblemFieldsTest.class.getClassLoader(), new Class<?>[] {CursorStreamProvider.class},
        (self, method, arguments) -> method.getName().equals("openCursor") ? cursor(bytes) : null);
  }

  private static CursorStream cursor(byte[] bytes) {
    ByteArrayInputStream in = new ByteArrayInputStream(bytes);
    return new CursorStream() {
      @Override
      public int read() {
        return in.read();
      }

      @Override
      public long getPosition() {
        return bytes.length - in.available();
      }

      @Override
      public void seek(long position) {
        in.reset();
        in.skip(position);
      }

      @Override
      public void release() {
      }

      @Override
      public boolean isReleased() {
        return false;
      }

      @Override
      public org.mule.runtime.api.streaming.CursorProvider getProvider() {
        return null;
      }
    };
  }

  @Test
  @DisplayName("Forms of the problem")
  void formsOfTheProblem() throws Exception {
    Object object = new com.fasterxml.jackson.databind.ObjectMapper().readValue(BODY, Map.class);
    JsonNode text = trace(BODY).run();
    for (ContentReader.Source form : List.of(
        source(provider(BODY.getBytes(StandardCharsets.UTF_8)), "application/json"),
        source(object, "application/java"))) {
      Trace trace = new Trace("error");
      trace.problem = form;
      JsonNode event = trace.run();
      assertEquals(problemFields(text), problemFields(event));
      for (String field : problemFields(text)) {
        assertEquals(text.get(field), event.get(field), field);
      }
      assertEquals("ERROR", event.get("severity_text").asText());
    }
    Trace large = trace("{\"code\":\"" + "x".repeat(ContentReader.MAX_INPUT_BYTES) + "\"}");
    assertEquals(List.of(), problemFields(large.run()));
    assertTrue(large.warnings.toString().contains("1 MiB"), large.warnings.toString());
    // A stream that is not repeatable is not consumed.
    ByteArrayInputStream once = new ByteArrayInputStream(BODY.getBytes(StandardCharsets.UTF_8));
    Trace stream = new Trace("error");
    stream.problem = source(once, "application/json");
    assertEquals(List.of(), problemFields(stream.run()));
    assertEquals(BODY.length(), once.available());
  }

  @Test
  @DisplayName("Client and server errors")
  void clientAndServerErrors() {
    for (int status : new int[] {404, 504}) {
      Trace trace = trace(Map.of("status", status));
      trace.status = status;
      JsonNode event = trace.run();
      assertEquals(status == 404 ? "WARN" : "ERROR", event.get("severity_text").asText());
      assertEquals(status, event.get("http.response.status_code").asInt());
    }
  }

  @Test
  @DisplayName("Queue consumer")
  void queueConsumer() {
    JsonNode event = trace(Map.of("status", 500)).run();
    assertEquals("ERROR", event.get("severity_text").asText());
    assertFalse(event.has("http.response.status_code"));
  }

  @Test
  @DisplayName("Unusable status in the problem")
  void unusableStatusInTheProblem() {
    Trace trace = trace(Map.of("type", "urn:x:y")).at(Severity.DEBUG);
    assertEquals("DEBUG", trace.run().get("severity_text").asText());
  }

  @Test
  @DisplayName("Not given")
  void notGiven() {
    Trace trace = trace(null);
    trace.status = 503;
    trace.error = Errors.answered(Errors.of("HTTP", "INTERNAL_SERVER_ERROR", "500", null, null), "down", "text/plain");
    JsonNode event = trace.run();
    assertEquals("INFO", event.get("severity_text").asText());
    assertEquals(List.of(), problemFields(event));
    assertFalse(event.has("tenavu.upstream.body"));
    assertFalse(event.has("http.response.status_code"));
    // A null typed as JSON is not a problem either.
    Trace none = new Trace("error");
    none.problem = source("null", "application/json");
    assertEquals("INFO", none.run().get("severity_text").asText());
    assertTrue(none.warnings.isEmpty());
  }
}
