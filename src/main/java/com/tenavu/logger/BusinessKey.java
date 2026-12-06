/*
 * The business key's rules (contract section 1, "Business key" and "Sending it on"). Why: plain
 * Java, so the value rule, the data policy check and what may be sent are tested without a
 * runtime, against the contract's vectors. What can go wrong: nothing is thrown; a value the
 * rules refuse gives null, and a key is never cut or masked.
 */
package com.tenavu.logger;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.util.JsonRecyclerPools;

import com.tenavu.logger.internal.policy.DataPolicy;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Locale;
import java.util.Map;

/** The value of {@code tenavu.business.key}. */
final class BusinessKey {

  static final String FIELD = "tenavu.business.key";
  /** The request header a server.start adopts, and a caller sends. */
  static final String HEADER = "x-tenavu-business-key";
  /** The JMS user property a consumer.start adopts, and a publisher sends. */
  static final String PROPERTY = "tenavu_business_key";
  static final int MAX_CODE_POINTS = 128;

  /** What an expression gave that is no scalar: it is given, and the value rule leaves it out. */
  static final Object UNUSABLE = new Object();

  // No buffer recycling, as everywhere: Jackson's default would hold the application's classes.
  private static final JsonFactory JSON =
      JsonFactory.builder().recyclerPool(JsonRecyclerPools.nonRecyclingPool()).build();

  private BusinessKey() {
  }

  /**
   * The contract's value rule: a string, a boolean or a whole number as a string, without ASCII
   * white space at the ends, of 1 to 128 code points; null for anything else.
   */
  static String value(Object value) {
    String text;
    if (value instanceof CharSequence chars) {
      text = chars.toString();
    } else if (value instanceof Boolean bool) {
      text = bool.toString();
    } else if (value instanceof Number number) {
      text = whole(number);
    } else {
      text = null;
    }
    if (text == null) {
      return null;
    }
    int from = 0;
    int to = text.length();
    while (from < to && isSpace(text.charAt(from))) {
      from++;
    }
    while (to > from && isSpace(text.charAt(to - 1))) {
      to--;
    }
    String trimmed = text.substring(from, to);
    return trimmed.isEmpty() || trimmed.codePointCount(0, trimmed.length()) > MAX_CODE_POINTS ? null : trimmed;
  }

  /**
   * A value received in a header or a property: the value rule, and no comma, because an
   * intermediary may fold a repeated header into one line "A, B" (RFC 9110). Null otherwise.
   */
  static String received(Object value) {
    String key = value(value);
    return key == null || key.indexOf(',') >= 0 ? null : key;
  }

  /** U+0009, U+000A, U+000C, U+000D and U+0020, and no other. */
  private static boolean isSpace(char c) {
    return c == ' ' || c == '\t' || c == '\n' || c == '\f' || c == '\r';
  }

  /** The plain decimal digits of a number with a whole value; null with a fraction or too long. */
  private static String whole(Number value) {
    BigDecimal number;
    if (value instanceof BigDecimal decimal) {
      number = decimal;
    } else if (value instanceof BigInteger integer) {
      number = new BigDecimal(integer);
    } else {
      try {
        // The text of an integer, a long, a double or a float is exact enough; NaN is refused.
        number = new BigDecimal(value.toString());
      } catch (NumberFormatException e) {
        return null;
      }
    }
    if (number.signum() == 0) {
      return "0";
    }
    number = number.stripTrailingZeros();
    // The digits are counted before they are written: 1e999999999 is never expanded.
    if (number.scale() > 0 || (long) number.precision() - number.scale() > MAX_CODE_POINTS) {
      return null;
    }
    return number.toPlainString();
  }

  /**
   * The scalar an expression gave, read by its media type: null when it gave nothing, and
   * {@link #UNUSABLE} when it gave something that is not one scalar or cannot be read without
   * consuming it. A value the runtime types as JSON arrives as JSON text.
   */
  static Object scalar(ContentReader.Source source) {
    if (source == null || source.value() == null) {
      return null;
    }
    try {
      String type = source.mediaType().toLowerCase(Locale.ROOT);
      boolean json = type.equals("application/json") || type.endsWith("+json");
      Object value = source.value();
      if (json) {
        return parse(ContentReader.text(source));
      }
      if (value instanceof CharSequence || value instanceof Number || value instanceof Boolean) {
        return value;
      }
      return type.equals("text/plain") ? ContentReader.text(source) : UNUSABLE;
    } catch (Exception | StackOverflowError e) {
      return UNUSABLE;
    }
  }

  private static Object parse(String text) throws IOException {
    try (JsonParser parser = JSON.createParser(text)) {
      JsonToken token = parser.nextToken();
      if (token == null) {
        return null;
      }
      Object value = switch (token) {
        case VALUE_STRING -> parser.getText();
        case VALUE_NUMBER_INT, VALUE_NUMBER_FLOAT -> parser.getDecimalValue();
        case VALUE_TRUE -> Boolean.TRUE;
        case VALUE_FALSE -> Boolean.FALSE;
        case VALUE_NULL -> null;
        default -> UNUSABLE;
      };
      return value != UNUSABLE && parser.nextToken() != null ? UNUSABLE : value;
    }
  }

  /** Whether the floor and the detectors of the policy leave the key as it is. */
  static boolean passes(DataPolicy policy, String key) {
    return policy.maskAttributes(Map.of(FIELD, key)).value() instanceof Map<?, ?> masked
        && key.equals(masked.get(FIELD));
  }

  /**
   * The value a call may carry: the value rule, no comma (a receiver does not adopt one),
   * printable ASCII only (so that it cannot add a header line) and nothing a detector of
   * {@code core} matches; null otherwise.
   */
  static String sent(DataPolicy core, Object value) {
    String key = value(value);
    return key != null && key.indexOf(',') < 0 && key.chars().allMatch(c -> c >= ' ' && c <= '~')
        && passes(core, key) ? key : null;
  }
}
