/* Contract section 2, "Layers", "How layers combine", "Packs" and "Company packs". */
package com.tenavu.logger.internal.policy;

import static com.tenavu.logger.internal.policy.Fixture.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PolicyLayersTest {

  @TempDir
  Path root;

  private static final String ACME_PACK = """
      names: { personal: [staffNumber] }
      """;

  private static Object mask(DataPolicy policy, Object value) {
    return policy.mask(Section.CONTENT, value).value();
  }

  @Test
  @DisplayName("Application policy file")
  void applicationPolicyFile() {
    DataPolicy policy = new Fixture(root).policy("mode: strict").load();

    assertEquals(map("a", "[REDACTED]"), mask(policy, map("a", "hello")));
  }

  @Test
  @DisplayName("No application policy")
  void noApplicationPolicy() {
    DataPolicy policy = new Fixture(root).load();

    assertEquals(map("a", "hello", "to", "[REDACTED]"),
        mask(policy, map("a", "hello", "password", "x", "to", "a@example.com")));
  }

  @Test
  @DisplayName("Property without a policy")
  void propertyWithoutAPolicy() {
    DataPolicy policy = new Fixture(root).property("tenavu.policy.mode", "strict").load();

    assertEquals(map("a", "[REDACTED]"), mask(policy, map("a", "hello")));
  }

  @Test
  @DisplayName("Diamond extends")
  void aSharedParentIsAppliedOnceAtItsFirstPosition() {
    // base says redact; left, applied after it, says remove; right also extends base. If base
    // were applied again after left, redact would win back.
    DataPolicy policy = new Fixture(root)
        .company("base", "fields: [{ name: dob, class: personal, action: redact }]")
        .company("left", "extends: [base]\nfields: [{ name: dob, class: personal, action: remove }]")
        .company("right", "extends: [base]")
        .policy("extends: [left, right]")
        .load();

    assertEquals(map(), mask(policy, map("dob", "1990-01-02")));
  }

  @Test
  void laterLayersWinPerKeyAndAllowAndPacksAreUnions() {
    DataPolicy policy = new Fixture(root)
        .company("acme-base", """
            mode: strict
            allow: [orderId]
            packs: [uk]
            detectors: { email: false, ip_address: false }
            classes: { personal: { action: hash } }
            fields: [{ name: Date_Of_Birth, class: personal, action: remove }]
            """)
        .policy("""
            extends: [acme-base]
            mode: default
            allow: [status]
            detectors: { email: true }
            classes: { personal: { action: redact } }
            fields: [{ name: dateofbirth, class: personal }]
            """)
        .load();

    assertEquals(map("orderId", "a@example.com", "status", "b@example.com", "mail", "[REDACTED]",
            "ip", "203.0.113.7", "dateOfBirth", "[REDACTED]", "nino", "[REDACTED]"),
        mask(policy, map("orderId", "a@example.com", "status", "b@example.com", "mail", "c@example.com",
            "ip", "203.0.113.7", "dateOfBirth", "1990-01-02", "nino", "x")));
  }

  @Test
  @DisplayName("Company pack")
  void companyPack() {
    DataPolicy policy = new Fixture(root).pack("acme-uk", "acme-uk", ACME_PACK).policy("packs: [acme-uk]").load();

    assertEquals(map("staffNumber", "[REDACTED]", "note", "ok"),
        mask(policy, map("staffNumber", "7", "note", "ok")));
  }

  @Test
  @DisplayName("Shipped pack from the module")
  void shippedPackFromTheModule() {
    DataPolicy policy = new Fixture(root).policy("packs: [uk]").load();

    assertEquals(map("postcode", "[REDACTED]", "msg", "NI [REDACTED]"),
        mask(policy, map("postcode", "SW1A 1AA", "msg", "NI AB123456C")));
  }

  @Test
  @DisplayName("Company rules beside uk")
  void companyRulesBesideUk() {
    DataPolicy policy = new Fixture(root).pack("acme-uk", "acme-uk", ACME_PACK).policy("packs: [uk, acme-uk]").load();

    assertEquals(map("postcode", "[REDACTED]", "staffNumber", "[REDACTED]"),
        mask(policy, map("postcode", "SW1A 1AA", "staffNumber", "7")));
  }

  @Test
  @DisplayName("Unlisted pack without a hyphen")
  void unlistedPackWithoutAHyphen() {
    DataPolicy policy = new Fixture(root).pack("acme", "acme", ACME_PACK).load();

    assertEquals(map("staffNumber", "7"), mask(policy, map("staffNumber", "7")));
  }

  @Test
  @DisplayName("Misspelt mode")
  void misspeltMode() {
    for (String mode : new String[] {"strictt", "STRICT", ""}) {
      PolicyException error = assertThrows(PolicyException.class,
          () -> new Fixture(root).property("tenavu.policy.mode", mode).load());
      assertTrue(error.getMessage().contains("tenavu.policy.mode"), error.getMessage());
    }
  }

  @Test
  @DisplayName("Empty hash key")
  void emptyHashKeyCountsAsAbsent() {
    DataPolicy policy = new Fixture(root).policy("fields: [{ name: ref, class: personal, action: hash }]")
        .property("tenavu.policy.hash_key", "").load();
    CapturingLogs.MESSAGES.clear();

    assertEquals(Map.of("ref", "[REDACTED]"), mask(policy, Map.of("ref", "one")));
    assertEquals(Map.of("ref", "[REDACTED]"), mask(policy, Map.of("ref", "two")));

    assertEquals(1, CapturingLogs.MESSAGES.stream().filter(m -> m.startsWith("WARN")).count());
  }
}
