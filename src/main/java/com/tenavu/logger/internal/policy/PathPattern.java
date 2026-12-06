/*
 * The paths a policy names in fields and allow. Why: "content.customers[].name" and
 * "content.*.id" are compared segment by segment, never as text.
 */
package com.tenavu.logger.internal.policy;

import java.util.ArrayList;
import java.util.List;

/** A policy path: a root, keys, {@code []} for any array index and {@code *} for one key. */
record PathPattern(List<String> segments) {

  /** Marks an array element; a real key is wrapped by {@link #key} so it cannot collide. */
  static final String ITEM = "[]";
  private static final String ANY_KEY = "*";

  static String key(String name) {
    return "k:" + name;
  }

  static PathPattern parse(String path) {
    List<String> segments = new ArrayList<>();
    String[] parts = path.split("\\.", -1);
    for (int i = 0; i < parts.length; i++) {
      String part = parts[i];
      int items = 0;
      while (part.endsWith(ITEM)) {
        part = part.substring(0, part.length() - ITEM.length());
        items++;
      }
      // The first part is the root, which is stored as it is.
      segments.add(i == 0 || part.equals(ANY_KEY) ? part : key(part));
      for (int n = 0; n < items; n++) {
        segments.add(ITEM);
      }
    }
    return new PathPattern(List.copyOf(segments));
  }

  /** Whether a location (root, then {@link #key} or {@link #ITEM} entries) is this path. */
  boolean matches(List<String> location) {
    if (location.size() != segments.size()) {
      return false;
    }
    for (int i = 0; i < segments.size(); i++) {
      String wanted = segments.get(i);
      String actual = location.get(i);
      boolean same = wanted.equals(ANY_KEY) ? !actual.equals(ITEM) : wanted.equals(actual);
      if (!same) {
        return false;
      }
    }
    return true;
  }
}
