/*
 * Finds a pack pattern that repeats a group without bound. Why: the contract requires every
 * repetition to be bounded or over a single character class, and such a pattern can keep the
 * caller's thread busy for minutes. It does not find every slow pattern: bounded repetitions
 * can still backtrack badly. Comments mode is rejected too: under it, spaces and comments
 * may stand between a group and its repetition, and the check would not see it.
 */
package com.tenavu.logger.internal.policy;

import java.util.regex.Pattern;

/** Reads a pattern that already compiles; escapes, quotes and character classes are skipped. */
final class Repetitions {

  private static final Pattern UNBOUNDED = Pattern.compile("[*+]|\\{[0-9]+,\\}");
  private static final Pattern BACK_REFERENCE = Pattern.compile("[1-9][0-9]*|k<[^>]*>");

  /** A flag group that turns {@code x} on; flags after a {@code -} are turned off. */
  private static final Pattern COMMENTS_ON = Pattern.compile("\\(\\?[a-wyzA-Z]*x");

  private Repetitions() {
  }

  /** Also true for a pattern that turns comments mode on. */
  static boolean unboundedOverAGroup(String regex) {
    int classDepth = 0;
    for (int i = 0; i < regex.length(); i++) {
      char c = regex.charAt(i);
      if (c == '\\') {
        if (regex.startsWith("\\Q", i)) {
          int end = regex.indexOf("\\E", i + 2);
          i = end < 0 ? regex.length() : end + 1;
          continue;
        }
        // A back reference repeats what a group matched, so it counts as a group.
        var reference = BACK_REFERENCE.matcher(regex).region(i + 1, regex.length());
        if (classDepth == 0 && reference.lookingAt() && unboundedAt(regex, reference.end())) {
          return true;
        }
        i++;
      } else if (c == '[') {
        classDepth++;
      } else if (c == ']' && classDepth > 0) {
        classDepth--;
      } else if (c == '(' && classDepth == 0
          && COMMENTS_ON.matcher(regex).region(i, regex.length()).lookingAt()) {
        return true;
      } else if (c == ')' && classDepth == 0 && unboundedAt(regex, i + 1)) {
        return true;
      }
    }
    return false;
  }

  private static boolean unboundedAt(String regex, int index) {
    return UNBOUNDED.matcher(regex).region(index, regex.length()).lookingAt();
  }
}
