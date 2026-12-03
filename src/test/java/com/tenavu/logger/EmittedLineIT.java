/*
 * Every line the MUnit suites wrote to tenavu.logger, validated against the pinned schema. Why:
 * this is what an application's log holds, and the file also proves the suites ran: a suite
 * folder that is not copied only warns, and the build would stay green.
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
  private static final int LINES_THE_SUITES_WRITE = 59;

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
}
