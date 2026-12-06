/*
 * Builds an application classpath out of files in a temporary directory, so each test loads a
 * policy the way an application would.
 */
package com.tenavu.logger.internal.policy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

final class Fixture {

  private final Path root;
  private final Map<String, String> properties = new LinkedHashMap<>();

  Fixture(Path root) {
    this.root = root;
  }

  Fixture file(String resource, String content) {
    try {
      Path path = root.resolve(resource);
      Files.createDirectories(path.getParent());
      Files.writeString(path, content);
      return this;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The application policy; {@code body} are the keys after the format number. */
  Fixture policy(String body) {
    return file("tenavu/policy.yaml", "tenavu_policy: 1\n" + body);
  }

  Fixture company(String name, String body) {
    return file("tenavu/policies/" + name + ".yaml", "tenavu_policy: 1\n" + body);
  }

  Fixture pack(String fileName, String name, String body) {
    return file("tenavu/packs/" + fileName + ".yaml", "tenavu_pack: 1\nname: " + name + "\n" + body);
  }

  Fixture property(String name, String value) {
    properties.put(name, value);
    return this;
  }

  DataPolicy load() {
    try {
      ClassLoader classpath = new URLClassLoader(new URL[] {root.toUri().toURL()}, null);
      return DataPolicy.load(classpath, name -> Optional.ofNullable(properties.get(name)));
    } catch (MalformedURLException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** A map in the order given: key, value, key, value. */
  static Map<String, Object> map(Object... pairs) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      map.put((String) pairs[i], pairs[i + 1]);
    }
    return map;
  }

  static Optional<String> none(String name) {
    return Optional.empty();
  }
}
