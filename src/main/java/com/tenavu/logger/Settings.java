/*
 * The properties tenavu.log.headers, the headers an event at DEBUG carries (contract section 1,
 * "DEBUG"), tenavu.api.layer and tenavu.business_key.adopt ("API layer", "Business key") and
 * tenavu.summary.enabled ("Summary") and the debug session's four ("Debug session", DebugSession). Why: plain Java, so a wrong value is tested without a
 * runtime. What can go wrong: a wrong value throws IllegalArgumentException naming the property, which fails the deployment;
 * the message never repeats the value.
 */
package com.tenavu.logger;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** The parsed properties. */
record Settings(List<String> headers, String apiLayer, boolean adopt, boolean summary,
    DebugSession.Config debug) {

  static final String HEADERS = "tenavu.log.headers";
  static final String DEFAULT_HEADERS = "content-type,accept,user-agent,x-correlation-id";
  static final String LAYER = "tenavu.api.layer";
  static final String ADOPT = "tenavu.business_key.adopt";
  static final String SUMMARY = "tenavu.summary.enabled";
  private static final String EXPERIENCE = "experience";
  private static final Set<String> LAYERS = Set.of(EXPERIENCE, "process", "system");

  /** Reads the properties; absent or empty, each takes its default. */
  static Settings of(Function<String, Optional<String>> property) {
    return of(property, Instant.now());
  }

  /** As {@link #of(Function)}, at the moment {@code now} of the deployment, which the debug session's end is checked against. */
  static Settings of(Function<String, Optional<String>> property, Instant now) {
    String layer = layer(property.apply(LAYER).orElse(""));
    return new Settings(headers(property.apply(HEADERS).orElse("")), layer,
        adopt(property.apply(ADOPT).orElse(""), layer), summary(property.apply(SUMMARY).orElse("")),
        DebugSession.parse(property, now));
  }

  /** Compared exactly; null when the application names none. */
  private static String layer(String value) {
    if (value.isEmpty()) {
      return null;
    }
    if (!LAYERS.contains(value)) {
      throw new IllegalArgumentException(LAYER + " must be experience, process or system");
    }
    return value;
  }

  /** By default a received key is adopted, except where the callers are outside the company. */
  private static boolean adopt(String value, String layer) {
    if (value.isEmpty()) {
      return !EXPERIENCE.equals(layer);
    }
    if (!value.equals("true") && !value.equals("false")) {
      throw new IllegalArgumentException(ADOPT + " must be true or false");
    }
    return value.equals("true");
  }

  /** Compared exactly; absent or empty is true. */
  private static boolean summary(String value) {
    if (!value.isEmpty() && !value.equals("true") && !value.equals("false")) {
      throw new IllegalArgumentException(SUMMARY + " must be true or false");
    }
    return !value.equals("false");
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
