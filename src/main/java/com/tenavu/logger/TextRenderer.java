/*
 * The text rendering of contract section 1, "Renderings": one line for a person, built from the
 * final event (after masking and the size limit), and the same fields as text for the MDC.
 * Why: plain Java, pinned by the contract's rendering vectors. It adds no value and never shows
 * what masking removed.
 */
package com.tenavu.logger;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Renders an event as the text line. */
final class TextRenderer {

  private static final String TRACE_POINT = "tenavu.trace_point";
  private static final String CORRELATION = "tenavu.correlation_id";
  /** Written first, or the same on every line, or nested: not written as key=value. */
  private static final Set<String> NOT_AS_PAIR = Set.of("timestamp", "severity_text", "severity_number", "body",
      TRACE_POINT, CORRELATION, "service.name", "service.version", "deployment.environment.name",
      "tenavu.contract.version", "tenavu.content", "tenavu.payload");
  private static final char[] HEX = "0123456789ABCDEF".toCharArray();

  private TextRenderer() {
  }

  /** The message: the line and, when {@code debug}, a line each for the content and the payload. */
  static String render(Map<String, Object> event, boolean debug) {
    StringBuilder out = new StringBuilder(256);
    out.append(plain(event.get("timestamp"))).append(' ').append(plain(event.get("severity_text"))).append(' ');
    Object point = event.get(TRACE_POINT);
    if (point == null) {
      out.append('-');
    } else {
      escape(out, plain(point), false);
    }
    out.append(' ');
    escape(out, plain(event.get("body")), false);
    out.append(" correlation_id=");
    escape(out, plain(event.get(CORRELATION)), false);
    List<String> keys = new ArrayList<>();
    for (String key : event.keySet()) {
      if (!NOT_AS_PAIR.contains(key)) {
        keys.add(key);
      }
    }
    keys.sort(TextRenderer::byCodePoint);
    for (String key : keys) {
      out.append(' ').append(key).append('=');
      pair(out, event.get(key));
    }
    if (debug) {
      nested(out, "content", event.get("tenavu.content"), event.containsKey("tenavu.content"));
      nested(out, "payload", event.get("tenavu.payload"), event.containsKey("tenavu.payload"));
    }
    return out.toString();
  }

  /** Every field as the MDC holds it: text, a nested value or an array as JSON. */
  static Map<String, String> fields(Map<String, Object> event) {
    Map<String, String> fields = new LinkedHashMap<>();
    event.forEach((key, value) -> {
      if (value != null) {
        fields.put(key, value instanceof String text ? text : compact(value));
      }
    });
    return fields;
  }

  private static void nested(StringBuilder out, String name, Object value, boolean present) {
    if (present) {
      out.append("\n    ").append(name).append('=');
      json(out, value);
    }
  }

  private static void pair(StringBuilder out, Object value) {
    if (value instanceof String text && isBare(text)) {
      out.append(text);
    } else {
      json(out, value);
    }
  }

  /** A non-empty string with no space, quote, equals sign or character of the escape list but a backslash. */
  private static boolean isBare(String text) {
    if (text.isEmpty()) {
      return false;
    }
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c != '\\' && (c == ' ' || c == '"' || c == '=' || needsEscape(c))) {
        return false;
      }
    }
    return true;
  }

  private static boolean needsEscape(char c) {
    return c <= 0x1F || c >= 0x7F && c <= 0x9F || c == '\u2028' || c == '\u2029' || c == '\\';
  }

  private static String compact(Object value) {
    StringBuilder out = new StringBuilder();
    json(out, value);
    return out.toString();
  }

  private static String plain(Object value) {
    return value == null ? "" : value.toString();
  }

  /** JSON with no whitespace; strings escaped as the contract says. */
  private static void json(StringBuilder out, Object value) {
    if (value == null) {
      out.append("null");
    } else if (value instanceof Map<?, ?> map) {
      out.append('{');
      boolean first = true;
      for (Map.Entry<?, ?> entry : map.entrySet()) {
        if (!first) {
          out.append(',');
        }
        first = false;
        quoted(out, String.valueOf(entry.getKey()));
        out.append(':');
        json(out, entry.getValue());
      }
      out.append('}');
    } else if (value instanceof List<?> list) {
      out.append('[');
      for (int i = 0; i < list.size(); i++) {
        if (i > 0) {
          out.append(',');
        }
        json(out, list.get(i));
      }
      out.append(']');
    } else if (value instanceof BigDecimal decimal) {
      out.append(decimal.toPlainString());
    } else if (value instanceof Number || value instanceof Boolean) {
      out.append(value);
    } else {
      quoted(out, value.toString());
    }
  }

  private static void quoted(StringBuilder out, String text) {
    out.append('"');
    escape(out, text, true);
    out.append('"');
  }

  /** JSON's escapes, plus the rest of the escape list as {@code \}u and four uppercase hex digits. */
  private static void escape(StringBuilder out, String text, boolean quotes) {
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      switch (c) {
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        case '"' -> out.append(quotes ? "\\\"" : "\"");
        default -> {
          if (needsEscape(c)) {
            out.append("\\u").append(HEX[c >> 12 & 15]).append(HEX[c >> 8 & 15])
                .append(HEX[c >> 4 & 15]).append(HEX[c & 15]);
          } else {
            out.append(c);
          }
        }
      }
    }
  }

  private static int byCodePoint(String a, String b) {
    int i = 0;
    int j = 0;
    while (i < a.length() && j < b.length()) {
      int x = a.codePointAt(i);
      int y = b.codePointAt(j);
      if (x != y) {
        return Integer.compare(x, y);
      }
      i += Character.charCount(x);
      j += Character.charCount(y);
    }
    return Integer.compare(a.length() - i, b.length() - j);
  }
}
