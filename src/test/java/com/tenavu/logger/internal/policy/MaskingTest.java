/* Rules, actions and modes that the vectors do not pin. */
package com.tenavu.logger.internal.policy;

import static com.tenavu.logger.internal.policy.Fixture.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class MaskingTest {

  @TempDir
  Path root;

  /** Detector id, the characters its pre-check looks for, and text it matches. */
  static Stream<Arguments> preChecks() {
    return Stream.of(
        Arguments.of("jwt", "J", "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2ln"),
        Arguments.of("bearer", "bB", "bEARER abcdefgh12"),
        Arguments.of("basic", "bB", "BASIC dTpw"),
        Arguments.of("pem_private_key", "-", "-----BEGIN PRIVATE KEY-----\nMII"),
        Arguments.of("secret_assignment", "=:>", "password=abc"),
        Arguments.of("secret_assignment", "=:>", "<token>abc</token>"),
        Arguments.of("iban", "0123456789", "GB82WEST12345698765432"),
        Arguments.of("iban", "0123456789", "GB82 WEST 1234 5698 7654 32"),
        Arguments.of("phone_e164", "+", "+447700900123"),
        Arguments.of("email", "@", "a@example.com"),
        Arguments.of("ip_address", ".:", "203.0.113.7"),
        Arguments.of("ip_address", ".:", "2001:0db8:0000:0000:0000:ff00:0042:8329"),
        Arguments.of("pan", "0123456789", "4111 1111 1111 1111"));
  }

  @ParameterizedTest(name = "{0} without {1}")
  @MethodSource("preChecks")
  @DisplayName("Pre-check changes nothing")
  void preCheckSkipsOnlyWhatCannotMatch(String id, String triggers, String match) {
    Detector detector = Stream.concat(CoreDetectors.SECRETS.stream(), CoreDetectors.NEUTRAL.stream())
        .filter(d -> d.id().equals(id)).findFirst().orElse(null);
    if (detector != null) {
      assertTrue(detector.mayMatch().test(match), "the pre-check must let a match through");
      assertFalse(detector.find(match).isEmpty());
    } else {
      assertFalse(PanScanner.find(match).isEmpty());
    }
    // Strings built from the pieces of a match, without the characters the pre-check needs.
    String alphabet = (match + "abcXYZ019 +-.:@=_%/eyJ").chars()
        .filter(c -> triggers.indexOf(c) < 0)
        .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
        .toString();
    List<String> values = new ArrayList<>();
    values.add(match.replaceAll("[" + Pattern.quote(triggers) + "]", ""));
    Random random = new Random(1);
    for (int i = 0; i < 3000; i++) {
      StringBuilder value = new StringBuilder();
      for (int n = random.nextInt(60); n > 0; n--) {
        value.append(alphabet.charAt(random.nextInt(alphabet.length())));
      }
      values.add(value.toString());
    }
    for (String value : values) {
      if (detector == null) {
        assertTrue(PanScanner.find(value).isEmpty(), value);
      } else {
        // The patterns themselves, with no pre-check, find nothing either.
        assertTrue(detector.patterns().stream().noneMatch(p -> p.matcher(value).find()), value);
      }
    }
  }

  @Test
  @DisplayName("Hash without a key warns once")
  void hashWithoutAKeyWarnsOnce() {
    DataPolicy policy = new Fixture(root).policy("fields: [{ name: ref, class: personal, action: hash }]").load();
    CapturingLogs.MESSAGES.clear();

    assertEquals(map("ref", "[REDACTED]"), policy.mask(Section.CONTENT, map("ref", "one")).value());
    assertEquals(map("ref", "[REDACTED]"), policy.mask(Section.CONTENT, map("ref", "two")).value());

    assertEquals(1, CapturingLogs.MESSAGES.stream().filter(m -> m.startsWith("WARN")).count());
  }

  @Test
  @DisplayName("Allow by path")
  void allowByPathExemptsOnlyThatPath() {
    DataPolicy policy = new Fixture(root).policy("""
        fields: [{ name: email, class: personal }]
        allow: [content.sender.email]
        """).load();

    Masked masked = policy.mask(Section.CONTENT,
        map("sender", map("email", "a@example.com"), "recipient", map("email", "b@example.com")));

    assertEquals(map("sender", map("email", "a@example.com"), "recipient", map("email", "[REDACTED]")),
        masked.value());
    assertEquals(List.of("content.recipient.email"), masked.paths());
  }

  @Test
  void aPathRuleBeatsANameRuleAndAFieldsRuleBeatsAPackName() {
    DataPolicy policy = new Fixture(root).policy("""
        packs: [uk]
        fields:
          - { name: ref, class: personal, action: remove }
          - { path: "content.items[].ref", class: pci }
          - { path: "content.*.code", class: personal, action: remove }
          - { name: postcode, class: pci }
        """).load();

    Masked masked = policy.mask(Section.CONTENT, map(
        "items", List.of(map("ref", "123456789")),
        "order", map("code", "x", "ref", "y"),
        "postcode", "SW1A 1AA"));

    assertEquals(map("items", List.of(map("ref", "*****6789")), "order", map(), "postcode", "****" + " 1AA"),
        masked.value());
  }

  @Test
  void hashAndRemoveApplyToDetectorsByClass() {
    DataPolicy hashed = new Fixture(root.resolve("hash"))
        .policy("classes: { personal: { action: hash }, pci: { action: remove } }")
        .property("tenavu.policy.hash_key", "test-key").load();
    DataPolicy removed = new Fixture(root.resolve("remove"))
        .policy("classes: { personal: { action: remove } }").load();

    // The HMAC of the vector default-hash-with-key.
    assertEquals("to hmac:f4ec100211f13d19d596a3b4a8d60f6a now",
        hashed.mask(Section.CONTENT, "to alice@example.com now").value());
    assertEquals("card [REDACTED]", hashed.mask(Section.CONTENT, "card 4111111111111111").value());
    assertEquals("to [REDACTED]", removed.mask(Section.CONTENT, "to alice@example.com").value());
    // Two kinds of detector in one span are not shown in part, even with the same class.
    assertEquals("[REDACTED]", hashed.mask(Section.CONTENT, "+447700900123@example.com").value());
  }

  @Test
  void aRuleHashesTheValueWithItsSecretsAlreadyReplaced() {
    DataPolicy policy = new Fixture(root).policy("fields: [{ name: h, class: personal, action: hash }]")
        .property("tenavu.policy.hash_key", "k").load();

    Object first = policy.mask(Section.CONTENT, map("h", "Bearer aaaaaaaaaaaa")).value();
    Object second = policy.mask(Section.CONTENT, map("h", "Bearer bbbbbbbbbbbb")).value();

    assertEquals(first, second);
  }

  @Test
  void aSecretHeldAsTextIsReplacedWithinItsLimits() {
    DataPolicy policy = new Fixture(root).load();
    String longValue = "x".repeat(300);

    Masked masked = policy.mask(Section.CONTENT, map(
        "longer", "newPassword=abc db_password=x token_type=bearer",
        "placeholder", "page=2&access_token=REDACTED",
        "limit", "token=" + longValue,
        "spaces", "pin  :  1234 ok",
        "case", "CLIENTSECRET=abc",
        "twoTabs", "4111\t\t1111\t\t1111\t\t1111"));

    assertEquals(map(
        "longer", "newPassword=abc db_password=x token_type=bearer",
        "placeholder", "page=2&access_token=REDACTED",
        // The value is read up to 256 characters; what is left of it stays (a documented limit).
        "limit", "[REDACTED]" + "x".repeat(44),
        "spaces", "[REDACTED] ok",
        "case", "[REDACTED]",
        "twoTabs", "4111\t\t1111\t\t1111\t\t1111"), masked.value());
    assertEquals(List.of("content.limit", "content.spaces", "content.case"), masked.paths());
  }

  @Test
  void aPackDetectorSeesTheTextTheFloorLeftAndNumbersToo() {
    DataPolicy policy = new Fixture(root).policy("packs: [uk]").load();

    Masked masked = policy.mask(Section.CONTENT, map("n", 9434765919L, "amount", 10));

    assertEquals(map("n", "[REDACTED]", "amount", BigDecimal.TEN), masked.value());
    assertEquals(List.of("content.n"), masked.paths());
  }

  @Test
  void aSecretOrPanKeyIsChangedAndItsSubtreeRecordedAtTheParent() {
    DataPolicy policy = new Fixture(root).load();

    Masked masked = policy.mask(Section.CONTENT,
        map("m", map("Bearer abcdefghij", map("password", "x", "ok", "y"))));

    assertEquals(map("m", map("[REDACTED]", map("ok", "y"))), masked.value());
    assertEquals(List.of("content.m"), masked.paths());
    assertEquals(Map.of(), policy.mask(Section.CONTENT, Map.of()).value());
  }
}
