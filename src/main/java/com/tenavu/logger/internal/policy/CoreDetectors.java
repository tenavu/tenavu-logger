/*
 * The detectors the core has, as the contract's table writes them. Why: they are code, not
 * configuration; the floor ones cannot be turned off.
 */
package com.tenavu.logger.internal.policy;

import com.tenavu.logger.internal.policy.Rules.DataClass;

import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Contract section 2, "Detectors". {@code pan} is a procedure ({@link PanScanner}). Each
 * {@code mayMatch} names a character the pattern cannot match without.
 */
final class CoreDetectors {

  private static final Predicate<String> ANY = match -> true;

  static final List<Detector> SECRETS = List.of(
      detector("jwt", DataClass.SECRET, text -> text.contains("eyJ"), ANY,
          "(?<![A-Za-z0-9_-])eyJ[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]*){2,4}"),
      detector("bearer", DataClass.SECRET, CoreDetectors::hasB, ANY,
          "(?i)(?<![A-Za-z0-9_])Bearer(?:[ \\t\\u00A0:+]|%20){1,8}[A-Za-z0-9._~+/=-]{8,}"),
      detector("basic", DataClass.SECRET, CoreDetectors::hasB, ANY,
          "(?i)(?<![A-Za-z0-9_])Basic(?:[ \\t\\u00A0:+]|%20){1,8}[A-Za-z0-9+/=]{4,}"),
      detector("secret_assignment", DataClass.SECRET,
          text -> text.indexOf('=') >= 0 || text.indexOf(':') >= 0 || text.indexOf('>') >= 0, ANY,
          "(?i)(?<![A-Za-z0-9_-])(?:client[_.-]?secret|secret|(?:access|refresh|id)[_.-]?token|token|(?:proxy[_.-]?)?authorization|(?:set[_.-]?)?cookie|(?:x[_.-]?)?api[_.-]?key|private[_.-]?key|passwd|password|pwd|cvv|cvc|pin|track[_.-]?data)\\\\?[\\\"']?[ \\t]{0,8}[=:][ \\t]{0,8}(?!(?-i:REDACTED)(?![^ \\t\\r\\n\\f\\\"'&<>]))(?:\\\\?\\\"[^\\\"\\r\\n]{1,256}\\\"|'[^'\\r\\n]{1,256}'|[^ \\t\\r\\n\\f\\\"'&<>]{1,256})",
          "(?i)(?<![A-Za-z0-9_-])(?:(?:proxy[_.-]?)?authorization|(?:set[_.-]?)?cookie)[ \\t]{0,8}:[ \\t]{0,8}[^\\r\\n]{1,512}",
          "(?i)<(?:[A-Za-z][A-Za-z0-9._-]{0,31}:)?(?:client[_.-]?secret|secret|(?:access|refresh|id)[_.-]?token|token|(?:proxy[_.-]?)?authorization|(?:set[_.-]?)?cookie|(?:x[_.-]?)?api[_.-]?key|private[_.-]?key|passwd|password|pwd|cvv|cvc|pin|track[_.-]?data)(?:[ \\t\\r\\n][^<>]{0,256})?>[ \\t\\r\\n]{0,8}(?:<!\\[CDATA\\[)?[^<]{1,256}"),
      detector("pem_private_key", DataClass.SECRET, text -> text.indexOf('-') >= 0, ANY,
          "-----BEGIN [A-Z ]*PRIVATE KEY(?: BLOCK)?-----"
              + "(?:[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY(?: BLOCK)?-----|[\\s\\S]*)"));

  /** On in {@code default} mode and switchable by policy; all of class {@code personal}. */
  static final List<Detector> NEUTRAL = List.of(
      detector("iban", DataClass.PERSONAL, CoreDetectors::hasDigit, Checksums::mod97,
          "(?<![A-Za-z0-9_])[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}(?![A-Za-z0-9_])",
          "(?<![A-Za-z0-9_])[A-Z]{2}[0-9]{2}(?: [A-Z0-9]{4}){3}(?![A-Za-z0-9_])",
          "(?<![A-Za-z0-9_])[A-Z]{2}[0-9]{2}(?: [A-Z0-9]{4}){4}(?![A-Za-z0-9_])",
          "(?<![A-Za-z0-9_])[A-Z]{2}[0-9]{2}(?: [A-Z0-9]{4}){5}(?![A-Za-z0-9_])",
          "(?<![A-Za-z0-9_])[A-Z]{2}[0-9]{2}(?: [A-Z0-9]{4}){6}(?![A-Za-z0-9_])",
          "(?<![A-Za-z0-9_])[A-Z]{2}[0-9]{2}(?: [A-Z0-9]{4}){7}(?![A-Za-z0-9_])",
          "(?<![A-Za-z0-9_])[A-Z]{2}[0-9]{2}(?: [A-Z0-9]{4}){2,7}(?: [A-Z0-9]{1,3})(?![A-Za-z0-9_])"),
      detector("phone_e164", DataClass.PERSONAL, text -> text.indexOf('+') >= 0, ANY,
          "\\+[1-9](?:[ .-]?[0-9]){7,14}(?![0-9])"),
      detector("email", DataClass.PERSONAL, text -> text.indexOf('@') >= 0, ANY,
          "(?<![A-Za-z0-9._%+\\u0080-\\uFFFF-])[A-Za-z0-9._%+\\u0080-\\uFFFF-]{1,254}"
              + "@[A-Za-z0-9\\u0080-\\uFFFF-]{1,63}(?:\\.[A-Za-z0-9\\u0080-\\uFFFF-]{1,63}){1,126}"),
      // IPv4, or full-form IPv6; compressed IPv6 is not detected in contract 1.0.
      detector("ip_address", DataClass.PERSONAL,
          text -> text.indexOf('.') >= 0 || text.indexOf(':') >= 0, ANY,
          "(?<![0-9.])(?:(?:25[0-5]|2[0-4][0-9]|1?[0-9]{1,2})\\.){3}"
              + "(?:25[0-5]|2[0-4][0-9]|1?[0-9]{1,2})(?![0-9])",
          "(?<![0-9A-Fa-f:])(?:[0-9A-Fa-f]{1,4}:){7}[0-9A-Fa-f]{1,4}(?![0-9A-Fa-f:])"));

  private CoreDetectors() {
  }

  private static Detector detector(String id, DataClass dataClass, Predicate<String> mayMatch,
      Predicate<String> check, String... patterns) {
    return new Detector(id, dataClass, mayMatch, check,
        List.of(patterns).stream().map(Pattern::compile).toList());
  }

  /** "Bearer" and "Basic" in any ASCII case start with this letter. */
  private static boolean hasB(String text) {
    return text.indexOf('b') >= 0 || text.indexOf('B') >= 0;
  }

  static boolean hasDigit(String text) {
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c >= '0' && c <= '9') {
        return true;
      }
    }
    return false;
  }
}
