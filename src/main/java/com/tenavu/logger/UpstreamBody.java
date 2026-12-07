/*
 * tenavu.upstream.body, the called system's error body (contract section 3, "In the log"). Why a
 * class of its own: it is the one body written above DEBUG, with its own media types, masking and
 * cut. JSON is masked as tenavu.payload is and written back as text; other text as a value outside
 * content and payload. A stream that is not repeatable is not read, so the handler still has it.
 * What can go wrong: nothing is thrown; what cannot be read is left out, with a warning.
 */
package com.tenavu.logger;

import com.tenavu.logger.internal.policy.DataPolicy;
import com.tenavu.logger.internal.policy.Masked;
import com.tenavu.logger.internal.policy.Section;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;

/** The text as written, and whether anything of it was masked. */
record UpstreamBody(String text, boolean masked) {

  static final String FIELD = "tenavu.upstream.body";
  static final int LIMIT = 2000;

  /** Null when there is nothing to write: no source, another media type, empty or unreadable. */
  static UpstreamBody read(DataPolicy policy, ContentReader.Source source, Warnings warnings) {
    if (source == null || source.value() == null) {
      return null;
    }
    String type = source.mediaType().toLowerCase(Locale.ROOT);
    boolean json = type.equals("application/json") || type.endsWith("+json");
    if (!json && !type.startsWith("text/") && !type.equals("application/xml") && !type.endsWith("+xml")) {
      return null;
    }
    try {
      String text = ContentReader.text(source);
      if (text.isEmpty()) {
        return null;
      }
      Masked masked = json
          ? policy.maskJson(Section.PAYLOAD, text)
          : policy.maskAttributes(Map.of(FIELD, text));
      Object value = masked.value();
      if (!json) {
        value = value instanceof Map<?, ?> map ? map.get(FIELD) : ContentReader.REDACTED;
      }
      if (value == null && !json) {
        return null;
      }
      String written = json && !ContentReader.REDACTED.equals(value) ? LogEvent.json(value) : String.valueOf(value);
      return new UpstreamBody(cut(written), !masked.paths().isEmpty());
    } catch (ContentReader.NotRead e) {
      warnings.warn(FIELD, "not-read", FIELD + " is left out: the response " + e.getMessage());
    } catch (IOException | RuntimeException | StackOverflowError e) {
      // The class only: the message can quote the body.
      warnings.warn(FIELD, "unreadable", FIELD + " is left out: it could not be read (" + e.getClass().getName() + ")");
    }
    return null;
  }

  private static String cut(String text) {
    if (text.codePointCount(0, text.length()) <= LIMIT) {
      return text;
    }
    return text.substring(0, text.offsetByCodePoints(0, LIMIT)) + "...";
  }
}
