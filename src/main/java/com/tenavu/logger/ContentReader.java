/*
 * Reads "content" or "payload" by its media type and masks it. Why: the media type, never the
 * Java class, says what a value is; and a stream must be left as the next processor needs it.
 * What can go wrong: nothing is thrown; what cannot be read becomes "[REDACTED]".
 */
package com.tenavu.logger;

import com.tenavu.logger.internal.policy.DataPolicy;
import com.tenavu.logger.internal.policy.Masked;
import com.tenavu.logger.internal.policy.Section;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import org.mule.runtime.api.streaming.bytes.CursorStream;
import org.mule.runtime.api.streaming.bytes.CursorStreamProvider;

/** Turns one source into the masked value of a section. */
final class ContentReader {

  /** Past this a text cannot fit the 7168-byte event, so it is not even parsed. */
  static final int MAX_INPUT_BYTES = 1024 * 1024;
  static final String REDACTED = "[REDACTED]";

  /** A parameter as Mule hands it over: the value and what its media type says it is. */
  record Source(Object value, String mediaType, Charset charset) {
  }

  /** Why a text source was not read; the message of the warning. */
  static final class NotRead extends Exception {

    private static final long serialVersionUID = 1L;

    private final String rule;

    private NotRead(String rule, String message) {
      super(message, null, false, false);
      this.rule = rule;
    }
  }

  private ContentReader() {
  }

  /** The masked value and its paths, or null when there is nothing to write. */
  static Masked read(DataPolicy policy, Section section, Source source, Warnings warnings) {
    if (source == null || source.value() == null) {
      return null;
    }
    String field = section.name().toLowerCase(Locale.ROOT);
    try {
      return masked(policy, section, source);
    } catch (NotRead e) {
      warnings.warn(field, e.rule, field + " " + e.getMessage() + ": written as " + REDACTED);
    } catch (IOException | RuntimeException | StackOverflowError e) {
      // The class only: the message of a read error can quote the data.
      warnings.warn(field, "unreadable",
          field + " could not be read (" + e.getClass().getName() + "): written as " + REDACTED);
    }
    return redacted(field);
  }

  /** Whether a media type, already in lower case, is read as JSON. */
  static boolean isJson(String type) {
    return type.equals("application/json") || type.equals("text/json") || type.endsWith("+json");
  }

  private static Masked redacted(String field) {
    return new Masked(REDACTED, List.of(field));
  }

  private static Masked masked(DataPolicy policy, Section section, Source source)
      throws IOException, NotRead {
    String type = source.mediaType().toLowerCase(Locale.ROOT);
    boolean json = isJson(type);
    if (json || type.equals("text/plain")) {
      String text = text(source);
      if (text.isEmpty()) {
        return null;
      }
      return json ? policy.maskJson(section, text) : policy.mask(section, text);
    }
    if (type.equals("application/java")) {
      // A stream here is not one of the types the policy accepts, so it is redacted unread.
      return "".equals(source.value()) ? null : policy.mask(section, source.value());
    }
    return redacted(section.name().toLowerCase(Locale.ROOT));
  }

  /** The text of a source, a repeatable stream read with a cursor of its own. */
  static String text(Source source) throws IOException, NotRead {
    Object value = source.value();
    Charset charset = source.charset() == null ? StandardCharsets.UTF_8 : source.charset();
    if (value instanceof CharSequence chars) {
      // The length first: encoding a huge text only to refuse it would cost as much again.
      if (chars.length() > MAX_INPUT_BYTES
          || chars.toString().getBytes(StandardCharsets.UTF_8).length > MAX_INPUT_BYTES) {
        throw tooLarge();
      }
      return withoutByteOrderMark(chars.toString());
    }
    return withoutByteOrderMark(new String(bytes(value), charset));
  }

  private static byte[] bytes(Object value) throws IOException, NotRead {
    if (value instanceof byte[] bytes) {
      return limited(bytes);
    }
    if (value instanceof CursorStreamProvider provider) {
      // A cursor of our own: whoever reads the value next gets another one, from the start.
      try (CursorStream cursor = provider.openCursor()) {
        return limited(cursor.readNBytes(MAX_INPUT_BYTES + 1));
      }
    }
    if (value instanceof CursorStream cursor) {
      long position = cursor.getPosition();
      try {
        return limited(cursor.readNBytes(MAX_INPUT_BYTES + 1));
      } finally {
        cursor.seek(position);
      }
    }
    if (value instanceof InputStream) {
      // Reading it would consume it, and the next processor would find it empty.
      throw new NotRead("non-repeatable", "is a stream that is not repeatable and was not read");
    }
    throw new IOException("Not a text value");
  }

  private static byte[] limited(byte[] bytes) throws NotRead {
    if (bytes.length > MAX_INPUT_BYTES) {
      throw tooLarge();
    }
    return bytes;
  }

  private static NotRead tooLarge() {
    return new NotRead("too-large", "is over 1 MiB and was not parsed");
  }

  private static String withoutByteOrderMark(String text) {
    return !text.isEmpty() && text.charAt(0) == '﻿' ? text.substring(1) : text;
  }
}
