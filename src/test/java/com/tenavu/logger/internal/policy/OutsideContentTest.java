/* Contract section 2, "Values outside content and payload". */
package com.tenavu.logger.internal.policy;

import static com.tenavu.logger.internal.policy.Fixture.map;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class OutsideContentTest {

  @TempDir
  Path root;

  private DataPolicy policy(String body) {
    return new Fixture(root).policy(body).property("tenavu.policy.hash_key", "k").load();
  }

  private static void assertMasked(DataPolicy policy, Map<String, Object> input, Map<String, Object> output,
      String... paths) {
    Masked masked = policy.maskAttributes(input);
    assertEquals(output, masked.value());
    assertEquals(List.of(paths), masked.paths());
  }

  @Test
  @DisplayName("Secret in an attribute")
  void secretInAnAttribute() {
    assertMasked(policy(""), map("http.request.header.x", "Bearer abcdefgh1234"),
        map("http.request.header.x", "[REDACTED]"), "http.request.header.x");
  }

  @Test
  @DisplayName("Stack trace")
  void stackTrace() {
    assertMasked(policy(""), map("exception.stacktrace", "at pay(4111111111111111)"),
        map("exception.stacktrace", "at pay(************1111)"), "exception.stacktrace");
  }

  @Test
  @DisplayName("Detectors in effect")
  void detectorsInEffect() {
    assertMasked(policy("packs: [uk]\ndetectors: { email: false }"),
        map("body", "a@example.com has AB123456C"),
        map("body", "a@example.com has [REDACTED]"), "body");
  }

  @Test
  @DisplayName("Upstream code of a cause: left out when a detector in effect would change it")
  void upstreamCodeOfACause() {
    Map<String, Object> caused = map("tenavu.problem.causes", List.of(
        map("type", "urn:x:y", "status", 400, "referenceId", "a", "upstreamCode", "AB123456C"),
        map("type", "urn:x:y", "status", 400, "referenceId", "b", "upstreamCode", "PROCESSING_HALTED")));
    // Without the pack the code is no secret; with it the cause keeps all but the code, and no path is recorded.
    assertMasked(policy(""), caused, caused);
    assertMasked(policy("packs: [uk]"), caused, map("tenavu.problem.causes", List.of(
        map("type", "urn:x:y", "status", 400, "referenceId", "a"),
        map("type", "urn:x:y", "status", 400, "referenceId", "b", "upstreamCode", "PROCESSING_HALTED"))));
  }

  @Test
  @DisplayName("Envelope fields untouched")
  void envelopeFieldsUntouched() {
    Map<String, Object> envelope = map();
    for (String key : new String[] {"timestamp", "severity_text", "severity_number", "trace_id", "span_id",
        "service.name", "service.version", "deployment.environment.name", "tenavu.contract.version",
        "tenavu.correlation_id", "tenavu.masked_fields", "tenavu.truncated"}) {
      envelope.put(key, "a@example.com 4111111111111111");
    }

    assertMasked(policy("mode: strict"), envelope, envelope);
  }

  @Test
  @DisplayName("Other service and severity keys")
  void otherServiceAndSeverityKeys() {
    assertMasked(policy(""),
        map("service.namespace", "a@example.com", "severity_detail.contact", "b@example.com"),
        map("service.namespace", "[REDACTED]", "severity_detail.contact", "[REDACTED]"),
        "service.namespace", "severity_detail.contact");
  }

  @Test
  @DisplayName("Last segment")
  void floorNameInTheLastSegment() {
    assertMasked(policy(""), map("service.token", "abc123", "http.request.header.authorization", "abc123"),
        map(), "service.token", "http.request.header.authorization");
  }

  @Test
  @DisplayName("Several segments")
  void floorNameOverSeveralSegments() {
    assertMasked(policy(""), map("com.acme.api.key", "k", "app.client.secret", "s", "x.track.data", "t"),
        map(), "com.acme.api.key", "app.client.secret", "x.track.data");
  }

  @Test
  @DisplayName("Floor name elsewhere in the key")
  void floorNameElsewhereInTheKey() {
    Map<String, Object> input = map("app.token.type", "opaque", "app.tokenizer", "opaque", "app.api.key.id", "1");

    assertMasked(policy(""), input, input);
  }

  @Test
  @DisplayName("Card number and floor name in one key")
  void cardNumberAndFloorNameInOneKey() {
    assertMasked(policy(""), map("com.acme.4111111111111111.token", "x"), map());
  }

  @Test
  @DisplayName("Strict mode and body")
  void strictModeAndBody() {
    assertMasked(policy("mode: strict"), map("body", "mail a@example.com sent", "http.route", "/orders", "n.x", 3),
        map("body", "mail [REDACTED] sent", "http.route", "/orders", "n.x", new BigDecimal(3)), "body");
  }

  @Test
  @DisplayName("Rules and allow ignored")
  void rulesAndAllowIgnored() {
    DataPolicy policy = policy("""
        packs: [uk]
        fields: [{ name: postcode, class: personal }]
        allow: [exception.message]
        """);

    assertMasked(policy, map("postcode", "SW1A 1AA", "exception.message", "to a@example.com"),
        map("postcode", "SW1A 1AA", "exception.message", "to [REDACTED]"), "exception.message");
  }

  @Test
  @DisplayName("Floor name as a key")
  void floorNameAsAKey() {
    assertMasked(policy(""), map("client.secret", "x", "app.id", "7"), map("app.id", "7"), "client.secret");
  }

  @Test
  @DisplayName("User id")
  void userId() {
    for (String mode : new String[] {"default", "strict"}) {
      assertMasked(policy("mode: " + mode), map("user.id", "u-1"), map("user.id", "[REDACTED]"), "user.id");
    }
  }

  @Test
  @DisplayName("User id under hash")
  void userIdUnderHash() {
    for (String action : new String[] {"hash", "remove"}) {
      assertMasked(policy("classes: { personal: { action: " + action + " } }"), map("user.id", "a@example.com"),
          map("user.id", "[REDACTED]"), "user.id");
    }
  }

  @Test
  @DisplayName("Array attribute")
  void arrayAttribute() {
    assertMasked(policy(""), map("app.tags", List.of("new", "a@example.com", "b@example.com")),
        map("app.tags", List.of("new", "[REDACTED]", "[REDACTED]")), "app.tags");
  }

  @Test
  @DisplayName("Number in an array")
  void numberInAnArray() {
    assertMasked(policy(""), map("app.refs", List.of(1, 4111111111111111L)),
        map("app.refs", "[REDACTED]"), "app.refs");
  }

  @Test
  @DisplayName("Card number as a key")
  void cardNumberAsAKey() {
    assertMasked(policy(""), map("app.card.4111111111111111", "x", "body", "ok"), map("body", "ok"));
  }

  @Test
  void aNestedValueOfAnAttributeIsRedacted() {
    assertMasked(policy(""), map("app.object", Map.of("password", "x")), map("app.object", "[REDACTED]"),
        "app.object");
  }

  @Test
  @DisplayName("Card number as an envelope key")
  void cardNumberAsAnEnvelopeKey() {
    assertMasked(policy("mode: default"),
        map("service.4111111111111111", "x", "severity_4111111111111111", "y", "service.name", "orders"),
        map("service.name", "orders"));
  }

  @Test
  @DisplayName("Object under an envelope key")
  void objectUnderAnEnvelopeKey() {
    assertMasked(policy("mode: default"),
        map("service.name", map("password", "s3cret"), "severity_text", java.util.List.of("a@example.com"),
            "tenavu.masked_fields", java.util.List.of("content.password")),
        map("service.name", "[REDACTED]", "severity_text", "[REDACTED]",
            "tenavu.masked_fields", java.util.List.of("content.password")),
        "service.name", "severity_text");
  }

  @Test
  void onlySingleValuesOfAcceptedTypesPassUnderEnvelopeKeys() {
    assertMasked(policy("mode: default"),
        map("service.name", new Object(), "service.version", java.util.Optional.of("s3cret"),
            "trace_id", new StringBuilder("Bearer abcdefghijklmnop"), "severity_number", 9,
            "tenavu.truncated", true, "tenavu.masked_fields",
            java.util.List.of(map("password", "s3cret"))),
        map("service.name", "[REDACTED]", "service.version", "[REDACTED]", "trace_id", "[REDACTED]",
            "severity_number", new BigDecimal(9), "tenavu.truncated", true,
            "tenavu.masked_fields", "[REDACTED]"),
        "service.name", "service.version", "trace_id", "tenavu.masked_fields");
  }

  @Test
  void theListOfMaskedPathsIsCopied() {
    java.util.List<String> given = new java.util.ArrayList<>(java.util.List.of("content.password"));

    Object returned = ((Map<?, ?>) policy("mode: default")
        .maskAttributes(map("tenavu.masked_fields", given)).value()).get("tenavu.masked_fields");

    org.junit.jupiter.api.Assertions.assertEquals(given, returned);
    org.junit.jupiter.api.Assertions.assertNotSame(given, returned);
  }
}
