/*
 * Masking inside one string. Why: the order of detectors decides what leaks, so it lives in
 * one place, used for values, keys and numbers alike.
 */
package com.tenavu.logger.internal.policy;

import com.tenavu.logger.internal.policy.Rules.Action;
import com.tenavu.logger.internal.policy.Rules.DataClass;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Contract section 2, "Order", "last4 on a field" and the {@code hash} action. */
final class TextMasker {

  static final String REDACTED = "[REDACTED]";

  private static final Logger LOG = LoggerFactory.getLogger(TextMasker.class);
  private static final String HMAC = "HmacSHA256";
  private static final int HASH_BYTES = 16;
  private static final int SHOWN = 4;
  private static final String PAN = "pan";
  private static final String SECRET = "secret";

  private final Rules rules;
  private final AtomicBoolean warnedNoKey = new AtomicBoolean();

  TextMasker(Rules rules) {
    this.rules = rules;
  }

  /** A match of one kind, or several overlapping matches merged. */
  private record Span(int start, int end, Set<String> kinds) {
  }

  /**
   * Secret and PAN spans, and the neutral detectors that are on unless the value is allowed;
   * overlapping spans merge, touching spans stay apart.
   */
  private List<Span> spans(String text, boolean withNeutral) {
    List<Span> found = new ArrayList<>();
    for (Detector detector : CoreDetectors.SECRETS) {
      detector.find(text).forEach(r -> found.add(span(r, SECRET)));
    }
    if (CoreDetectors.hasDigit(text)) {
      PanScanner.find(text).forEach(r -> found.add(span(r, PAN)));
    }
    if (withNeutral) {
      for (Detector detector : CoreDetectors.NEUTRAL) {
        if (rules.neutralDetectorsOn().contains(detector.id())) {
          detector.find(text).forEach(r -> found.add(span(r, detector.id())));
        }
      }
    }
    found.sort(Comparator.comparingInt(Span::start));
    List<Span> merged = new ArrayList<>();
    for (Span next : found) {
      Span last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
      if (last != null && next.start() < last.end()) {
        last.kinds().addAll(next.kinds());
        merged.set(merged.size() - 1,
            new Span(last.start(), Math.max(last.end(), next.end()), last.kinds()));
      } else {
        merged.add(next);
      }
    }
    return merged;
  }

  private static Span span(Detector.Range range, String kind) {
    Set<String> kinds = new LinkedHashSet<>();
    kinds.add(kind);
    return new Span(range.start(), range.end(), kinds);
  }

  /** What a value that no name or path rule handles becomes: steps 1 and 3 of "Order". */
  String detect(String text, boolean allowed) {
    String out = replace(text, spans(text, !allowed));
    if (!allowed) {
      for (Detector detector : rules.packDetectors()) {
        out = replacePack(out, detector);
      }
    }
    return out;
  }

  /** The floor alone, as it applies to a key. */
  String floor(String text) {
    return replace(text, spans(text, false));
  }

  /** Step 2 of "Order": only the merged spans that hold a secret are replaced. */
  String withoutSecrets(String text) {
    List<Span> secrets = spans(text, true).stream().filter(s -> s.kinds().contains(SECRET)).toList();
    return replace(text, secrets);
  }

  private String replace(String text, List<Span> spans) {
    if (spans.isEmpty()) {
      return text;
    }
    StringBuilder out = new StringBuilder(text.length());
    int copied = 0;
    for (Span span : spans) {
      out.append(text, copied, span.start()).append(replacement(text.substring(span.start(), span.end()), span.kinds()));
      copied = span.end();
    }
    return out.append(text.substring(copied)).toString();
  }

  private String replacement(String match, Set<String> kinds) {
    // A secret, or any mix of detectors, is never shown in part.
    if (kinds.contains(SECRET) || kinds.size() > 1) {
      return REDACTED;
    }
    return byClass(match, kinds.contains(PAN) ? DataClass.PCI : DataClass.PERSONAL);
  }

  private String replacePack(String text, Detector detector) {
    List<Detector.Range> found = detector.find(text);
    if (found.isEmpty()) {
      return text;
    }
    StringBuilder out = new StringBuilder(text.length());
    int copied = 0;
    for (Detector.Range range : found) {
      out.append(text, copied, range.start())
          .append(byClass(text.substring(range.start(), range.end()), detector.dataClass()));
      copied = range.end();
    }
    return out.append(text.substring(copied)).toString();
  }

  /** What a detector's match becomes: it cannot disappear from a string, so remove redacts. */
  private String byClass(String match, DataClass dataClass) {
    Action action = rules.actionOf(dataClass);
    if (dataClass == DataClass.PCI && action == Action.LAST4) {
      // One asterisk for every digit but the last four; separators are dropped.
      String digits = Checksums.digits(match);
      return digits.length() > SHOWN ? last4(digits) : REDACTED;
    }
    if (dataClass == DataClass.PERSONAL && action == Action.HASH) {
      return hash(match);
    }
    return REDACTED;
  }

  /** All characters but the last four become asterisks; four or fewer, all of them. */
  static String last4(String text) {
    int length = text.codePointCount(0, text.length());
    int hidden = length > SHOWN ? length - SHOWN : length;
    char[] stars = new char[hidden];
    Arrays.fill(stars, '*');
    return new String(stars) + text.substring(text.offsetByCodePoints(0, hidden));
  }

  /** {@code hmac:} and 16 bytes of HMAC-SHA256; without a key, redacted, warning once. */
  String hash(String value) {
    byte[] key = rules.hashKey();
    if (key == null) {
      if (warnedNoKey.compareAndSet(false, true)) {
        Warn.safely(LOG, "The policy asks for hash and tenavu.policy.hash_key is not set: values are redacted");
      }
      return REDACTED;
    }
    try {
      Mac mac = Mac.getInstance(HMAC);
      mac.init(new SecretKeySpec(key, HMAC));
      byte[] digest = mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
      return "hmac:" + HexFormat.of().formatHex(digest, 0, HASH_BYTES);
    } catch (GeneralSecurityException e) {
      // Every Java platform has HmacSHA256; the caller fails closed if one does not.
      throw new IllegalStateException(e);
    }
  }
}
