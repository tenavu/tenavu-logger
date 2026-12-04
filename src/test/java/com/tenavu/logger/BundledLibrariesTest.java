/*
 * The README's "Dependencies" table equals the libraries bundled with the connector. Why: users
 * check it against their security reports, and a version bump changes only pom.xml.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BundledLibrariesTest {

  private static final Pattern ROW =
      Pattern.compile("^\\| \\[`([^`:]+:[^`]+)`\\]\\([^)]*\\) \\| ([^ |]+) \\|", Pattern.MULTILINE);
  /** groupId:artifactId:type[:classifier]:version:scope. */
  private static final Pattern RESOLVED = Pattern.compile(
      "^ +([^: ]+:[^: ]+):[^: ]+(?::[^: ]+)??:([^: ]+):(?:compile|runtime)\\b", Pattern.MULTILINE);

  @Test
  @DisplayName("The README lists every bundled library with its version")
  void readmeListsTheBundledLibraries() throws Exception {
    assertEquals(bundledByMaven(), readmeTable());
  }

  private static Map<String, String> readmeTable() throws Exception {
    String readme = Files.readString(Path.of("README.md"));
    int start = readme.indexOf("\n## Dependencies\n");
    String section = readme.substring(start, readme.indexOf("\n## ", start + 1));
    Map<String, String> libraries = new TreeMap<>();
    Matcher row = ROW.matcher(section);
    while (row.find()) {
      libraries.put(row.group(1), row.group(2));
    }
    return libraries;
  }

  /**
   * What Maven resolves for compile and runtime, transitive ones included: the list the build
   * writes (maven-dependency-plugin in pom.xml).
   */
  private static Map<String, String> bundledByMaven() throws Exception {
    Map<String, String> libraries = new TreeMap<>();
    Matcher line = RESOLVED.matcher(Files.readString(Path.of("target/bundled-libraries.txt")));
    while (line.find()) {
      libraries.put(line.group(1), line.group(2));
    }
    return libraries;
  }
}
