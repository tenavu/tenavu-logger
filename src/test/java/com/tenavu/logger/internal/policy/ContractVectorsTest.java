/*
 * Conformance with the pinned tenavu-contract commit (src/test/resources/contract/commit).
 */
package com.tenavu.logger.internal.policy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ContractVectorsTest {

  private static final Path VECTORS = Path.of("src/test/resources/contract/vectors/masking");
  private static final Path PACK_VECTORS = Path.of("src/test/resources/contract/vectors/packs");

  @TempDir
  static Path work;

  /** The cases executed, by pinned file path, and the mismatches. */
  private static final VectorRunner.Report report =
      new VectorRunner.Report(new LinkedHashMap<>(), new ArrayList<>());

  @BeforeAll
  static void runVectors() throws IOException {
    for (Path folder : List.of(VECTORS, PACK_VECTORS)) {
      VectorRunner.Report run = VectorRunner.run(folder, work.resolve(folder.getFileName().toString()));
      run.executed().forEach((file, count) -> report.executed().put(folder.resolve(file).toString(), count));
      report.failures().addAll(run.failures());
    }
  }

  @Test
  @DisplayName("All vectors pass")
  void everyCaseOfEveryFileRunsAndMatches() throws IOException {
    assertEquals(List.of(), report.failures());
    Map<String, Integer> listed = new LinkedHashMap<>();
    for (String file : pinnedChecksums().keySet()) {
      if (file.startsWith(VECTORS + "/") || file.startsWith(PACK_VECTORS + "/")) {
        JsonNode cases = VectorRunner.JSON.readTree(Path.of(file).toFile()).get("cases");
        listed.put(file, cases.size());
      }
    }
    assertFalse(listed.isEmpty());
    assertEquals(listed, report.executed());
  }

  @Test
  @DisplayName("All vectors pass: the copies are the pinned ones")
  void copiesMatchTheirPinnedChecksums() throws IOException, NoSuchAlgorithmException {
    for (Map.Entry<String, String> pinned : pinnedChecksums().entrySet()) {
      byte[] digest = MessageDigest.getInstance("SHA-256")
          .digest(Files.readAllBytes(Path.of(pinned.getKey())));
      assertEquals(pinned.getValue(), HexFormat.of().formatHex(digest), pinned.getKey());
    }
    for (Path folder : List.of(VECTORS, PACK_VECTORS)) {
      try (Stream<Path> present = Files.list(folder)) {
        assertTrue(present.map(Path::toString).allMatch(pinnedChecksums()::containsKey),
            "a vector file is not in files.sha256");
      }
    }
  }

  @Test
  @DisplayName("A case does not match")
  void anAlteredExpectationFailsNamingTheCase() throws IOException {
    Path altered = Files.createDirectories(work.resolve("altered-vectors"));
    String original = Files.readString(VECTORS.resolve("layers.json"));
    Files.writeString(altered.resolve("layers.json"),
        original.replace("\"dateOfBirth\": \"[REDACTED]\"", "\"dateOfBirth\": \"1990-01-02\""));

    List<String> failures = VectorRunner.run(altered, work.resolve("altered")).failures();

    assertFalse(failures.isEmpty());
    assertTrue(failures.stream().allMatch(f -> f.startsWith("layers-company-applies")), failures.toString());
  }

  @Test
  @DisplayName("A case does not match: a pack that loads against the expectation")
  void aWrongPackExpectationFailsNamingTheCase() throws IOException {
    Path altered = Files.createDirectories(work.resolve("pack-vectors"));
    Files.writeString(altered.resolve("company.json"), """
        {"kind": "packs", "cases": [{"id": "wrong-pack",
          "pack": {"tenavu_pack": 1, "name": "acme-uk"}, "expected": {"loads": false}}]}
        """);

    List<String> failures = VectorRunner.run(altered, work.resolve("pack")).failures();

    assertEquals(1, failures.size(), failures.toString());
    assertTrue(failures.get(0).startsWith("wrong-pack "), failures.toString());
  }

  @Test
  void anUnknownKindOfVectorsFails() throws IOException {
    Path altered = Files.createDirectories(work.resolve("kind-vectors"));
    Files.writeString(altered.resolve("errors.json"), "{\"kind\": \"errors\", \"cases\": [{\"id\": \"x\"}]}");

    assertThrows(AssertionError.class, () -> VectorRunner.run(altered, work.resolve("kind")));
  }

  @Test
  void aLostTrailingZeroFails() throws IOException {
    Path altered = Files.createDirectories(work.resolve("zero-vectors"));
    Files.writeString(altered.resolve("zero.json"), """
        {"kind": "masking", "cases": [{"id": "trailing-zero", "input": {"content": {"amount": 1.5}},
          "expected": {"content": {"amount": 1.50}, "masked_fields": []}}]}
        """);

    List<String> failures = VectorRunner.run(altered, work.resolve("zero")).failures();

    assertEquals(2, failures.size(), failures.toString());
  }

  @Test
  @DisplayName("Floor cannot be lowered")
  void floorCannotBeLowered() {
    assertPass("floor-allow-does-not-exempt-floor", "floor-cannot-be-lowered", "floor-company-cannot-be-lowered");
  }

  @Test
  @DisplayName("Match that fails its check")
  void matchThatFailsItsCheckStays() {
    assertPass("floor-pan-fails-luhn", "default-iban-bad-checksum", "uk-nhs-invalid-checksum");
  }

  @Test
  @DisplayName("Pack not turned on")
  void packNotTurnedOn() {
    assertPass("uk-nino-without-pack");
  }

  private static void assertPass(String... ids) {
    Set<String> all = allIds();
    for (String id : ids) {
      assertTrue(all.contains(id), "no such vector: " + id);
      assertEquals(List.of(), report.failures().stream().filter(f -> f.startsWith(id + " ")).toList());
    }
  }

  private static Set<String> allIds() {
    try (Stream<Path> files = Files.list(VECTORS)) {
      return files.flatMap(file -> {
        try {
          return VectorRunner.JSON.readTree(file.toFile()).get("cases").findValuesAsText("id").stream();
        } catch (IOException e) {
          throw new AssertionError(e);
        }
      }).collect(Collectors.toSet());
    } catch (IOException e) {
      throw new AssertionError(e);
    }
  }

  private static Map<String, String> pinnedChecksums() throws IOException {
    Map<String, String> sums = new LinkedHashMap<>();
    for (String line : Files.readAllLines(Path.of("src/test/resources/contract/files.sha256"))) {
      String[] parts = line.split("\\s+");
      sums.put(parts[1], parts[0]);
    }
    return sums;
  }
}
