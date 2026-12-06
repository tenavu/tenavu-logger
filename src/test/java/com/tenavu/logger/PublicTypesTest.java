/*
 * The public top-level types of the jar. Why: a Java type published to Maven Central cannot be taken
 * back, and the connector promises only its XML names, functions, properties, categories and event
 * fields (openspec public-surface). A type another package needs stays public, so it lives in
 * `internal`; the four the Mule runtime loads by name are the only others.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PublicTypesTest {

  /** The classes the runtime loads by name: the extension, its operations and functions, and the one in registry-bootstrap.properties. */
  private static final Set<String> NAMED_BY_THE_RUNTIME = Set.of(
      "com.tenavu.logger.TenavuLoggerExtension",
      "com.tenavu.logger.LogOperations",
      "com.tenavu.logger.TraceFunctions",
      "com.tenavu.logger.AutomaticRegistration");

  @Test
  @DisplayName("a public top-level type is in internal, or one the runtime loads by name")
  void publicTypesOutsideInternal() throws Exception {
    Set<String> outside = new TreeSet<>();
    for (String name : topLevelClasses()) {
      boolean internal = name.startsWith("com.tenavu.logger.internal.");
      boolean isPublic = Modifier.isPublic(Class.forName(name, false, getClass().getClassLoader()).getModifiers());
      if (isPublic && !internal && !NAMED_BY_THE_RUNTIME.contains(name)) {
        outside.add(name);
      }
    }
    assertEquals(Set.of(), outside, "public types outside com.tenavu.logger.internal: move them there, or make them package-private");
  }

  @Test
  @DisplayName("the four classes named by the runtime are still public top-level types of the jar")
  void theRuntimeNamesExist() throws Exception {
    Set<String> found = Set.copyOf(topLevelClasses());
    assertEquals(NAMED_BY_THE_RUNTIME, Set.copyOf(NAMED_BY_THE_RUNTIME.stream().filter(found::contains).toList()),
        "a class the allow-list names is gone: remove it from the list");
    assertFalse(found.isEmpty());
  }

  /** The names of the top-level classes of target/classes (the main code), never nested ones. */
  private static List<String> topLevelClasses() throws IOException {
    Path root = Path.of(System.getProperty("tenavu.build.directory", "target"), "classes");
    try (Stream<Path> files = Files.walk(root)) {
      return files.filter(p -> p.toString().endsWith(".class"))
          .map(p -> root.relativize(p).toString().replace('/', '.').replaceAll("\\.class$", ""))
          .filter(n -> !n.contains("$") && !n.endsWith("package-info") && !n.endsWith("module-info")
              && n.startsWith("com.tenavu.logger"))
          .sorted().toList();
    }
  }
}
