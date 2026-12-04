/*
 * The two properties that shape how events are written: tenavu.log.format and tenavu.log.headers
 * (contract section 1, "Renderings" and "DEBUG"). Why: plain Java, so a wrong value is tested
 * without a runtime. What can go wrong: a wrong value throws IllegalArgumentException naming the
 * property, which fails the deployment; the message never repeats the value.
 */
package com.tenavu.logger;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** The parsed properties. */
record Settings(Format format, List<String> headers) {

  /** The rendering of the line. */
  enum Format { JSON, TEXT }

  static final String FORMAT = "tenavu.log.format";
  static final String HEADERS = "tenavu.log.headers";
  static final String DEFAULT_HEADERS = "content-type,accept,user-agent,x-correlation-id";

  /** Reads both; an absent or empty property takes its default. */
  static Settings of(Function<String, Optional<String>> property) {
    return new Settings(format(property.apply(FORMAT).orElse("")), headers(property.apply(HEADERS).orElse("")));
  }

  private static Format format(String value) {
    return switch (value) {
      case "", "json" -> Format.JSON;
      case "text" -> Format.TEXT;
      default -> throw new IllegalArgumentException(FORMAT + " must be json or text");
    };
  }

  private static List<String> headers(String value) {
    Set<String> names = new LinkedHashSet<>();
    for (String name : (value.isEmpty() ? DEFAULT_HEADERS : value).split(",", -1)) {
      if (name.isEmpty() || !name.chars().allMatch(Settings::isNameCharacter)) {
        throw new IllegalArgumentException(
            HEADERS + " must be a comma-separated list of names of letters, digits, - and _");
      }
      names.add(name.toLowerCase(java.util.Locale.ROOT));
    }
    return new ArrayList<>(names);
  }

  private static boolean isNameCharacter(int c) {
    return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-' || c == '_';
  }
}
