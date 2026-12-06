/*
 * Runs the contract's vectors against the engine (vectors/README.md): each case builds its files
 * on a classpath, then masks its input ("masking") or only loads its pack ("packs").
 */
package com.tenavu.logger.internal.policy;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

final class VectorRunner {

  static final ObjectMapper JSON = JsonMapper.builder()
      .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
      .configure(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES, false)
      .build();

  /** Cases executed per file name, and one line per mismatch. */
  record Report(Map<String, Integer> executed, List<String> failures) {
  }

  private VectorRunner() {
  }

  static Report run(Path vectors, Path work) throws IOException {
    Map<String, Integer> executed = new LinkedHashMap<>();
    List<String> failures = new ArrayList<>();
    List<Path> files;
    try (Stream<Path> listed = Files.list(vectors)) {
      files = listed.sorted().toList();
    }
    for (Path file : files) {
      int count = 0;
      JsonNode content = JSON.readTree(file.toFile());
      String kind = content.path("kind").asText();
      for (JsonNode vector : content.get("cases")) {
        Path directory = work.resolve(vector.get("id").asText());
        switch (kind) {
          case "masking" -> mask(vector, directory, failures);
          case "packs" -> load(vector, directory, failures);
          default -> throw new AssertionError("unknown kind of vectors '" + kind + "' in " + file);
        }
        count++;
      }
      executed.put(file.getFileName().toString(), count);
    }
    return new Report(executed, failures);
  }

  private static void load(JsonNode vector, Path work, List<String> failures) {
    JsonNode pack = vector.get("pack");
    String name = pack.get("name").asText();
    Fixture fixture = new Fixture(work)
        .file("tenavu/packs/" + name + ".yaml", pack.toString())
        .policy("packs: [" + name + "]");
    boolean loads;
    try {
      fixture.load();
      loads = true;
    } catch (PolicyException e) {
      loads = false;
    }
    if (loads != vector.get("expected").get("loads").asBoolean()) {
      failures.add(vector.get("id").asText() + " (load): expected loads=" + !loads + " but was " + loads);
    }
  }

  private static void mask(JsonNode vector, Path work, List<String> failures) throws IOException {
    String id = vector.get("id").asText();
    Fixture fixture = new Fixture(work);
    ObjectNode application = vector.has("policy") ? vector.get("policy").deepCopy() : null;
    if (vector.has("packs")) {
      application = application != null ? application : JSON.createObjectNode().put("tenavu_policy", 1);
      ArrayNode packs = application.withArray("/packs");
      vector.get("packs").forEach(packs::add);
    }
    // JSON is YAML, so the vector's policies are written as they are.
    if (application != null) {
      fixture.file("tenavu/policy.yaml", application.toString());
    }
    if (vector.has("policies")) {
      vector.get("policies").fields().forEachRemaining(
          e -> fixture.file("tenavu/policies/" + e.getKey() + ".yaml", e.getValue().toString()));
    }
    if (vector.has("environment")) {
      vector.get("environment").fields().forEachRemaining(
          e -> fixture.property(e.getKey(), e.getValue().asText()));
    }
    if (vector.has("company_packs")) {
      vector.get("company_packs").fields().forEachRemaining(
          e -> fixture.file("tenavu/packs/" + e.getKey() + ".yaml", e.getValue().toString()));
    }
    Files.createDirectories(work);
    DataPolicy policy = fixture.load();

    // Both input forms must give the expected output.
    for (boolean asText : new boolean[] {true, false}) {
      ObjectNode actual = JSON.createObjectNode();
      Set<String> paths = new HashSet<>();
      for (Section section : Section.values()) {
        JsonNode input = vector.get("input").get(section.path());
        if (input == null) {
          continue;
        }
        Masked masked = asText
            ? policy.maskJson(section, JSON.writeValueAsString(input))
            : policy.mask(section, JSON.treeToValue(input, Object.class));
        actual.set(section.path(), JSON.valueToTree(masked.value()));
        paths.addAll(masked.paths());
      }
      // Attributes are given as a map only: the engine takes no JSON text for them.
      JsonNode attributes = asText ? null : vector.get("input").get("attributes");
      if (attributes != null) {
        @SuppressWarnings("unchecked")
        Map<String, Object> map = JSON.treeToValue(attributes, Map.class);
        Masked masked = policy.maskAttributes(map);
        actual.set("attributes", JSON.valueToTree(masked.value()));
        paths.addAll(masked.paths());
      }
      // An attributes-only case has nothing to compare in the text pass.
      if (asText && vector.get("input").has("attributes")) {
        continue;
      }
      compare(id + (asText ? " (JSON text)" : " (maps)"), vector.get("expected"), actual, paths, failures);
    }
  }

  private static void compare(String id, JsonNode expected, ObjectNode actual, Set<String> paths,
      List<String> failures) {
    Set<String> expectedPaths = new HashSet<>();
    expected.get("masked_fields").forEach(p -> expectedPaths.add(p.asText()));
    ObjectNode wanted = expected.deepCopy();
    wanted.remove("masked_fields");
    // A number keeps its digits, trailing zeros included; only its Java type may differ.
    Comparator<JsonNode> numbers = (a, b) -> a.isNumber() && b.isNumber()
        ? a.decimalValue().toPlainString().compareTo(b.decimalValue().toPlainString())
        : Optional.of(a).filter(b::equals).map(x -> 0).orElse(1);
    if (!wanted.equals(numbers, actual)) {
      failures.add(id + ": expected " + wanted + " but was " + actual);
    }
    if (!expectedPaths.equals(paths)) {
      failures.add(id + ": expected paths " + expectedPaths + " but were " + paths);
    }
  }
}
