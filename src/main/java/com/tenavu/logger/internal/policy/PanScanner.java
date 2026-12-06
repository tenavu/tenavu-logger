/*
 * Finds card numbers. Why: a pattern alone would take "4111111111111111 123" as one failing
 * 19-digit run and leak the number, so the contract writes a procedure.
 */
package com.tenavu.logger.internal.policy;

import java.util.ArrayList;
import java.util.List;

/** Contract section 2, "The pan procedure". */
final class PanScanner {

  private static final int MIN_DIGITS = 13;
  private static final int MAX_DIGITS = 19;

  private PanScanner() {
  }

  static List<Detector.Range> find(String text) {
    List<Detector.Range> found = new ArrayList<>();
    int i = 0;
    while (i < text.length()) {
      if (!isDigit(text, i)) {
        i++;
        continue;
      }
      // One run: groups of digits with a single separator between them (see isSeparator).
      List<Detector.Range> groups = new ArrayList<>();
      int start = i;
      while (true) {
        int end = start;
        while (isDigit(text, end)) {
          end++;
        }
        groups.add(new Detector.Range(start, end));
        i = end;
        if (end < text.length() && isSeparator(text.charAt(end)) && isDigit(text, end + 1)) {
          start = end + 1;
        } else {
          break;
        }
      }
      Detector.Range hull = hullOfPassing(text, groups);
      if (hull != null) {
        found.add(hull);
      }
    }
    return found;
  }

  /** From the earliest start to the latest end of the candidates that pass Luhn, or null. */
  private static Detector.Range hullOfPassing(String text, List<Detector.Range> groups) {
    int from = -1;
    int to = -1;
    StringBuilder digits = new StringBuilder(MAX_DIGITS);
    for (int first = 0; first < groups.size(); first++) {
      digits.setLength(0);
      for (int last = first; last < groups.size(); last++) {
        Detector.Range group = groups.get(last);
        if (digits.length() + group.end() - group.start() > MAX_DIGITS) {
          break;
        }
        digits.append(text, group.start(), group.end());
        if (digits.length() >= MIN_DIGITS && Checksums.luhn(digits)) {
          from = from < 0 ? groups.get(first).start() : from;
          to = Math.max(to, group.end());
        }
      }
    }
    return from < 0 ? null : new Detector.Range(from, to);
  }

  /** A single space, hyphen, tab, no-break space (U+00A0) or narrow no-break space (U+202F). */
  private static boolean isSeparator(char c) {
    return c == ' ' || c == '-' || c == '\t' || c == '\u00A0' || c == '\u202F';
  }

  private static boolean isDigit(String text, int index) {
    return index < text.length() && text.charAt(index) >= '0' && text.charAt(index) <= '9';
  }
}
