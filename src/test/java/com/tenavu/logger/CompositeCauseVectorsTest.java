/*
 * The causes the contract's composite response vectors (vectors/errors/composite-response.json)
 * expect, carried by the problem of an error event, from the pinned commit: each one is logged with
 * its status, code, referenceId and upstreamCode, and the event is valid against the pinned schema.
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

class CompositeCauseVectorsTest {

  private static final Path FILE =
      Path.of("src/test/resources/contract/vectors/errors/composite-response.json");
  private static final List<String> MEMBERS = List.of("code", "referenceId", "upstreamCode");

  @Test
  @DisplayName("Every cause the contract's composite response vectors expect")
  void vectors() throws IOException {
    JsonNode file = new ObjectMapper().readTree(FILE.toFile());
    assertFalse(file.get("cases").isEmpty());
    int logged = 0;
    for (JsonNode vector : file.get("cases")) {
      JsonNode expected = vector.get("expected");
      if (expected.get("causes").isEmpty()) {
        continue;
      }
      String id = vector.get("id").asText();
      List<Object> causes = new ArrayList<>();
      for (JsonNode cause : expected.get("causes")) {
        Map<String, Object> given = new LinkedHashMap<>();
        given.put("type", "urn:tenavu:problem:" + cause.get("slug").asText());
        given.put("title", cause.get("slug").asText());
        given.put("status", cause.get("status").asInt());
        for (String member : MEMBERS) {
          if (cause.has(member)) {
            given.put(member, cause.get(member).asText());
          }
        }
        causes.add(given);
      }
      Map<String, Object> problem = new LinkedHashMap<>();
      problem.put("type", "urn:tenavu:problem:composite");
      problem.put("status", 502);
      problem.put("causes", causes);
      if (expected.has("causes_omitted")) {
        problem.put("causes_omitted", expected.get("causes_omitted").asInt());
      }
      Trace trace = new Trace("error");
      trace.problem = new ContentReader.Source(problem, "application/java", java.nio.charset.StandardCharsets.UTF_8);
      JsonNode event = trace.run();
      assertTrue(trace.warnings.isEmpty(), id + ": " + trace.warnings);
      JsonNode got = event.get("tenavu.problem.causes");
      assertEquals(expected.get("causes").size(), got.size(), id);
      for (int i = 0; i < got.size(); i++) {
        JsonNode want = expected.get("causes").get(i);
        assertEquals(want.get("status").asInt(), got.get(i).get("status").asInt(), id);
        for (String member : MEMBERS) {
          assertEquals(want.has(member) ? want.get(member).asText() : null,
              got.get(i).has(member) ? got.get(i).get(member).asText() : null, id + " " + member);
        }
      }
      assertEquals(expected.has("causes_omitted") ? expected.get("causes_omitted").asInt() : null,
          event.has("tenavu.problem.causes_omitted") ? event.get("tenavu.problem.causes_omitted").asInt() : null, id);
      logged++;
    }
    assertTrue(logged > 0);
  }
}
