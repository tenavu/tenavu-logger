/*
 * What stops a load. The invalid files are also given to the contract's schemas, so the checks
 * written by hand and the schemas cannot drift apart (design D3).
 */
package com.tenavu.logger.internal.policy;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

class PolicyLoadingTest {

  @TempDir
  Path root;

  private PolicyException failure(Fixture fixture) {
    return assertThrows(PolicyException.class, fixture::load);
  }

  private static void assertNames(PolicyException error, String expected) {
    assertTrue(error.getMessage().contains(expected), error.getMessage());
  }

  @Test
  @DisplayName("Shadowed uk pack")
  void shadowedUkPackListedOrNot() {
    Fixture unlisted = new Fixture(root.resolve("unlisted")).pack("uk", "uk", "");
    Fixture listed = new Fixture(root.resolve("listed")).pack("uk", "uk", "").policy("packs: [uk]");

    for (Fixture fixture : new Fixture[] {unlisted, listed}) {
      PolicyException error = failure(fixture);
      assertNames(error, "file:");
      assertNames(error, "tenavu/packs/uk.yaml");
    }
  }

  @Test
  @DisplayName("Company pack named as a shipped pack")
  void companyPackNamedAsAShippedPack() {
    PolicyException error = failure(new Fixture(root).pack("acme-uk", "uk", "").policy("packs: [acme-uk]"));

    assertNames(error, "shipped pack 'uk'");
    assertNames(error, "file:");
    assertNames(error, "tenavu/packs/acme-uk.yaml");
  }

  @Test
  @DisplayName("Company pack without a hyphen")
  void companyPackWithoutAHyphen() {
    assertNames(failure(new Fixture(root.resolve("listed")).pack("acme", "acme", "").policy("packs: [acme]")),
        "'acme'");
    assertNames(failure(new Fixture(root.resolve("inside")).pack("acme-uk", "acme", "").policy("packs: [acme-uk]")),
        "'acme'");
    assertNames(failure(new Fixture(root.resolve("file")).pack("acme", "acme-uk", "").policy("packs: [acme]")),
        "'acme'");
  }

  @Test
  @DisplayName("Missing company policy")
  void missingCompanyPolicy() {
    assertNames(failure(new Fixture(root).policy("extends: [acme-baseline]")), "tenavu/policies/acme-baseline.yaml");
    assertNames(failure(new Fixture(root).policy("packs: [acme-uk]")), "tenavu/packs/acme-uk.yaml");
  }

  @Test
  @DisplayName("Cycle")
  void cycle() {
    Fixture fixture = new Fixture(root)
        .company("a", "extends: [b]")
        .company("b", "extends: [a]")
        .policy("extends: [a]");

    assertNames(failure(fixture), "Cycle");
  }

  static Stream<String> invalidPolicies() {
    return Stream.of(
        "",
        "- a list",
        "mode: strict",
        "tenavu_policy: 2",
        "tenavu_policy: '1'",
        "tenavu_policy: 1\nunknown: true",
        "tenavu_policy: 1\nmode: Strict",
        "tenavu_policy: 1\nmode:",
        "tenavu_policy: 1\nextends: acme",
        "tenavu_policy: 1\nextends: [Acme]",
        "tenavu_policy: 1\npacks: [uk, uk]",
        "tenavu_policy: 1\nclasses: { secret: { action: remove } }",
        "tenavu_policy: 1\nclasses: { pci: { action: hash } }",
        "tenavu_policy: 1\nclasses: { personal: { action: last4 } }",
        "tenavu_policy: 1\nclasses: { personal: { colour: red } }",
        "tenavu_policy: 1\nfields: [{ class: personal }]",
        "tenavu_policy: 1\nfields: [{ name: a }]",
        "tenavu_policy: 1\nfields: [{ name: a, path: content.a, class: personal }]",
        "tenavu_policy: 1\nfields: [{ name: '', class: personal }]",
        "tenavu_policy: 1\nfields: [{ path: body.a, class: personal }]",
        "tenavu_policy: 1\nfields: [{ path: 'content.a[0]', class: personal }]",
        "tenavu_policy: 1\nfields: [{ name: a, class: secret, action: redact }]",
        "tenavu_policy: 1\nfields: [{ name: a, class: pci, action: hash }]",
        "tenavu_policy: 1\nfields: [{ name: a, class: personal, action: last4 }]",
        "tenavu_policy: 1\nallow: ['']",
        "tenavu_policy: 1\nallow: [1]",
        "tenavu_policy: 1\ndetectors: { pan: false }",
        "tenavu_policy: 1\ndetectors: { email: 'no' }");
  }

  static Stream<String> invalidPacks() {
    String head = "tenavu_pack: 1\nname: acme-uk\n";
    return Stream.of(
        "tenavu_pack: 1",
        "name: acme-uk",
        "tenavu_pack: 2\nname: acme-uk",
        "tenavu_pack: 1\nname: Acme-UK",
        head + "extra: 1",
        head + "description: [x]",
        head + "names: { other: [a] }",
        head + "names: { personal: [a, a] }",
        head + "detectors: []",
        head + "detectors: [{ id: a, class: personal, regex: x }]");
  }

  @ParameterizedTest
  @MethodSource("invalidPolicies")
  @DisplayName("Invalid file")
  void invalidPolicyIsRejectedByTheLoaderAndTheSchema(String yaml) throws IOException {
    assertNames(failure(new Fixture(root).file("tenavu/policy.yaml", yaml)), "tenavu/policy.yaml");
    assertFalse(schemaAccepts("policy", yaml), yaml);
  }

  @ParameterizedTest
  @MethodSource("invalidPacks")
  @DisplayName("Invalid file")
  void invalidPackIsRejectedByTheLoaderAndTheSchema(String yaml) throws IOException {
    Fixture fixture = new Fixture(root).policy("packs: [acme-uk]").file("tenavu/packs/acme-uk.yaml", yaml);

    assertNames(failure(fixture), "tenavu/packs/acme-uk.yaml");
    assertFalse(schemaAccepts("pack", yaml), yaml);
  }

  @Test
  void validFilesPassBothTheLoaderAndTheSchema() throws IOException {
    String policy = """
        tenavu_policy: 1
        extends: [acme-base]
        packs: [uk, acme-uk]
        mode: default
        classes: { pci: { action: redact }, personal: {} }
        fields:
          - { name: a, class: secret, action: remove }
          - { path: "content.a[].*", class: personal, action: hash }
        allow: [orderId]
        detectors: { email: true, iban: false }
        """;
    String pack = """
        tenavu_pack: 1
        name: acme-uk
        description: x
        names: { secret: [s], pci: [p], personal: [q] }
        """;
    // Only a shipped pack has patterns: the schema knows it by the name without '-'.
    String shipped = """
        tenavu_pack: 1
        name: uk
        detectors:
          - { id: a, class: pci, regex: x, checksum: { algorithm: luhn } }
          - { id: b, class: secret, regex: y, checksum: { algorithm: mod97 } }
          - { id: c, class: personal, regex: z, checksum: { algorithm: mod11, weights: [2, 1] } }
        """;
    assertTrue(schemaAccepts("policy", policy));
    assertTrue(schemaAccepts("pack", pack));
    assertTrue(schemaAccepts("pack", shipped));
    assertDoesNotThrow(() -> new Fixture(root)
        .company("acme-base", "")
        .file("tenavu/policy.yaml", policy)
        .file("tenavu/packs/acme-uk.yaml", pack)
        .load());
  }

  /** What the schema cannot say: the YAML must be readable. */
  @Test
  @DisplayName("Invalid file: unreadable")
  void unreadableYaml() {
    assertNames(failure(new Fixture(root.resolve("yaml")).file("tenavu/policy.yaml", "a: [")), "policy.yaml");
    assertNames(failure(new Fixture(root.resolve("twice")).file("tenavu/policy.yaml",
        "tenavu_policy: 1\nmode: strict\nmode: default")), "policy.yaml");
  }

  @Test
  @DisplayName("Company pack with a pattern")
  void companyPackWithAPattern() {
    assertRejectsDetectors("detectors: [{ id: a, class: personal, regex: x }]");
  }

  @Test
  @DisplayName("Empty detectors")
  void companyPackWithEmptyDetectors() {
    assertRejectsDetectors("detectors: []");
  }

  @Test
  @DisplayName("Unlisted pack with a pattern")
  void unlistedPackWithAPattern() {
    DataPolicy policy = new Fixture(root)
        .pack("acme-uk", "acme-uk",
            "names: { personal: [staffNumber] }\ndetectors: [{ id: a, class: personal, regex: x }]")
        .policy("packs: [uk]")
        .load();

    assertEquals(Fixture.map("staffNumber", "7"),
        policy.mask(Section.CONTENT, Fixture.map("staffNumber", "7")).value());
  }

  private void assertRejectsDetectors(String detectors) {
    PolicyException error = failure(new Fixture(root).pack("acme-uk", "acme-uk", detectors).policy("packs: [acme-uk]"));

    assertNames(error, "field names only");
    assertNames(error, "file:");
    assertNames(error, "tenavu/packs/acme-uk.yaml");
  }

  private static boolean schemaAccepts(String kind, String yaml) throws IOException {
    try (InputStream in = Files.newInputStream(
        Path.of("src/test/resources/contract/schemas", kind + ".schema.json"))) {
      Schema schema = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(in);
      Object parsed = new Load(LoadSettings.builder().build()).loadFromString(yaml);
      return schema.validate(VectorRunner.JSON.writeValueAsString(parsed), InputFormat.JSON).isEmpty();
    }
  }
}
