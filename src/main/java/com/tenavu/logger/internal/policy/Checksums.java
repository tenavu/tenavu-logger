/*
 * The three checksums a detector may ask for. Why: a match that fails its check is left alone.
 */
package com.tenavu.logger.internal.policy;

import java.util.List;
import java.util.function.Predicate;

/** Contract section 2, "Checksums". */
final class Checksums {

  private static final int NO_CHECK_DIGIT = 10;

  private Checksums() {
  }

  /** The decimal digits {@code 0-9} of a match, in order; other characters are dropped. */
  static String digits(String match) {
    StringBuilder out = new StringBuilder(match.length());
    for (int i = 0; i < match.length(); i++) {
      char c = match.charAt(i);
      if (c >= '0' && c <= '9') {
        out.append(c);
      }
    }
    return out.toString();
  }

  static boolean luhn(CharSequence digits) {
    if (digits.length() == 0) {
      return false;
    }
    int sum = 0;
    boolean twice = false;
    for (int i = digits.length() - 1; i >= 0; i--) {
      int d = digits.charAt(i) - '0';
      if (twice) {
        d = d * 2 > 9 ? d * 2 - 9 : d * 2;
      }
      sum += d;
      twice = !twice;
    }
    return sum % 10 == 0;
  }

  /** The IBAN check: first four characters moved to the end, letters as 10 to 35, mod 97 is 1. */
  static boolean mod97(String text) {
    String match = text.indexOf(' ') < 0 ? text : text.replace(" ", "");
    if (match.length() < 5) {
      return false;
    }
    String moved = match.substring(4) + match.substring(0, 4);
    int rest = 0;
    for (int i = 0; i < moved.length(); i++) {
      int value = Character.digit(moved.charAt(i), 36);
      if (value < 0) {
        return false;
      }
      rest = (rest * (value > 9 ? 100 : 10) + value) % 97;
    }
    return rest == 1;
  }

  /** Check digit {@code 11 - (sum mod 11)}, 11 read as 0; a result of 10 is invalid. */
  static Predicate<String> mod11(List<Integer> weights) {
    List<Integer> fixed = List.copyOf(weights);
    return match -> {
      String digits = digits(match);
      // One weight for each digit before the check digit.
      if (digits.length() != fixed.size() + 1) {
        return false;
      }
      long sum = 0;
      for (int i = 0; i < fixed.size(); i++) {
        sum += (long) (digits.charAt(i) - '0') * fixed.get(i);
      }
      int check = (int) (11 - sum % 11) % 11;
      return check != NO_CHECK_DIGIT && check == digits.charAt(digits.length() - 1) - '0';
    };
  }
}
