/*
 * One pattern detector, core or from a pack. Why: the core table and the packs are matched by
 * the same code.
 */
package com.tenavu.logger.internal.policy;

import com.tenavu.logger.internal.policy.Rules.DataClass;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A detector: its patterns, the check a match must pass, and a cheap test that is false only
 * when no pattern can match (design D6). A pack detector has no such test.
 */
record Detector(String id, DataClass dataClass, Predicate<String> mayMatch, Predicate<String> check,
    List<Pattern> patterns) {

  /** A match that passed the check, as a half-open range of the text. */
  record Range(int start, int end) {
  }

  List<Range> find(String text) {
    if (!mayMatch.test(text)) {
      return List.of();
    }
    List<Range> found = new ArrayList<>();
    for (Pattern pattern : patterns) {
      Matcher matcher = pattern.matcher(text);
      while (matcher.find()) {
        // A pack pattern may match nothing; there is then nothing to replace.
        if (matcher.end() > matcher.start() && check.test(matcher.group())) {
          found.add(new Range(matcher.start(), matcher.end()));
        }
      }
    }
    return found;
  }
}
