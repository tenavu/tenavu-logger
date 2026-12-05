/*
 * The property tenavu.log.headers, the headers an event at DEBUG carries (contract section 1,
 * "DEBUG"). Why: plain Java, so a wrong value is tested without a runtime. What can go wrong: a
 * wrong value throws IllegalArgumentException naming the property, which fails the deployment;
 * the message never repeats the value.
 */
package com.tenavu.logger;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** The parsed properties. */
record Settings(List<String> headers) {

  static final String HEADERS = "tenavu.log.headers";
  static final String DEFAULT_HEADERS = "content-type,accept,user-agent,x-correlation-id";

  /** Reads the property; absent or empty, it takes its default. */
  static Settings of(Function<String, Optional<String>> property) {
    return new Settings(headers(property.apply(HEADERS).orElse("")));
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
