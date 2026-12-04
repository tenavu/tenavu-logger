/*
 * Every line the MUnit suites wrote to tenavu.logger, and every JSON event that log-to-target
 * returned in them, validated against the pinned schema. Why: this is what an application's log
 * holds and what a target holds, and the files also prove the suites ran: a suite folder that is
 * not copied only warns, and the build would stay green.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EmittedLineIT {

  /** The events the suites of src/test/munit write at an enabled level; raise it with them. */
  private static final int LINES_THE_SUITES_WRITE = 91;
  /** The events the suites keep from log-to-target; raise it with them. */
  private static final int TARGETS_THE_SUITES_KEEP = 8;

  @Test
  @DisplayName("Minimal call, Line breaks: every line written is a valid event")
  void everyLineWrittenIsAValidEvent() throws IOException {
    Path file = Path.of(System.getProperty("tenavu.logger.lines"));
    assertTrue(Files.isRegularFile(file), "the MUnit suites wrote no log: " + file);
    List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
    assertTrue(lines.size() >= LINES_THE_SUITES_WRITE,
        "expected at least " + LINES_THE_SUITES_WRITE + " events, found " + lines.size());
    lines.forEach(EventSchema::valid);
  }

  @Test
  @DisplayName("Text and target: the JSON behind log-to-target is a valid event")
  void everyTargetIsAValidEvent() throws IOException {
    Path file = Path.of(System.getProperty("tenavu.logger.targets"));
    assertTrue(Files.isRegularFile(file), "the MUnit suites kept no target event: " + file);
    List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
    assertTrue(lines.size() >= TARGETS_THE_SUITES_KEEP,
        "expected at least " + TARGETS_THE_SUITES_KEEP + " events, found " + lines.size());
    lines.forEach(EventSchema::valid);
  }
}
