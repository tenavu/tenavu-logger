/*
 * Reads one policy or pack file and checks its shape. Why: the contract's JSON Schemas are
 * normative, and validating them at runtime would add a heavy dependency to every application,
 * so the checks are written here and a test holds them equal to the schemas (design D3).
 */
package com.tenavu.logger.internal.policy;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;

/** A parsed YAML object at a known location; every failed check names that location. */
final class PolicyFile {

  private final String location;

  private PolicyFile(String location) {
    this.location = location;
  }

  /** The file's top-level object, with the means to check it. */
  record Document(PolicyFile file, Map<?, ?> root) {
  }

  static Document read(URL url) {
    PolicyFile file = new PolicyFile(url.toString());
    Object root;
    try (InputStream in = url.openStream()) {
      root = new Load(LoadSettings.builder().setLabel(url.toString()).build()).loadFromInputStream(in);
    } catch (IOException | RuntimeException | StackOverflowError e) {
      throw new PolicyException("Cannot read " + url, e);
    }
    return new Document(file, file.object(root, "the file"));
  }

  PolicyException invalid(String what) {
    return new PolicyException("Invalid " + location + ": " + what);
  }

  Map<?, ?> object(Object value, String where) {
    if (value instanceof Map<?, ?> map) {
      return map;
    }
    throw invalid(where + " must be an object");
  }

  /** Rejects any key that is not listed, and requires the listed required ones. */
  void keys(Map<?, ?> map, String where, Set<String> allowed, String... required) {
    for (Object key : map.keySet()) {
      if (!(key instanceof String name) || !allowed.contains(name)) {
        throw invalid("unknown key '" + key + "' in " + where);
      }
    }
    for (String name : required) {
      if (!map.containsKey(name)) {
        throw invalid(where + " lacks '" + name + "'");
      }
    }
  }

  List<?> array(Object value, String where) {
    if (value instanceof List<?> list) {
      return list;
    }
    throw invalid(where + " must be an array");
  }

  String string(Object value, String where) {
    if (value instanceof String string) {
      return string;
    }
    throw invalid(where + " must be a string");
  }

  String oneOf(Object value, String where, Set<String> allowed) {
    if (value instanceof String string && allowed.contains(string)) {
      return string;
    }
    throw invalid(where + " must be one of " + allowed.stream().sorted().toList());
  }

  boolean bool(Object value, String where) {
    if (value instanceof Boolean bool) {
      return bool;
    }
    throw invalid(where + " must be true or false");
  }

  String matching(Object value, String where, Pattern pattern) {
    String string = string(value, where);
    if (!pattern.matcher(string).find()) {
      throw invalid(where + " '" + string + "' does not match " + pattern);
    }
    return string;
  }

  /** An array of unique, non-empty strings, each matching {@code pattern} when there is one. */
  List<String> strings(Object value, String where, Pattern pattern) {
    List<String> out = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    for (Object item : array(value, where)) {
      String string = pattern == null ? string(item, where) : matching(item, where, pattern);
      if (string.isEmpty() || !seen.add(string)) {
        throw invalid(where + " must hold unique, non-empty strings");
      }
      out.add(string);
    }
    return out;
  }

  /** A whole number of at least one. */
  int positive(Object value, String where) {
    if (value instanceof Number number) {
      BigDecimal exact = value instanceof BigInteger big ? new BigDecimal(big)
          : new BigDecimal(number.toString());
      if (exact.stripTrailingZeros().scale() <= 0 && exact.signum() > 0
          && exact.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) <= 0) {
        return exact.intValue();
      }
    }
    throw invalid(where + " must be a positive integer");
  }

  /** The format number: only 1 exists in contract 1.0. */
  void formatOne(Object value, String where) {
    if (!(value instanceof Number number) || number.doubleValue() != 1.0) {
      throw invalid(where + " must be 1");
    }
  }
}
