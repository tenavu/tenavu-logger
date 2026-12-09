/*
 * The error body an application passes to "error" as "problem" (contract section 3, "In the log"):
 * its tenavu.problem.* fields and the status that decides the severity. Why plain Java: every form
 * of the value and every member the event schema rejects is tested without a runtime. A text or a
 * stream is read as JSON, at most 1 MiB, and a stream is never consumed (ContentReader). What can
 * go wrong: nothing is thrown; what cannot be read or used is left out, with a warning that holds
 * no value.
 */
package com.tenavu.logger;

import com.tenavu.logger.internal.policy.DataPolicy;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The fields and the status of a problem; {@code status} is null when it has no usable one. */
record Problem(Map<String, Object> fields, Integer status) {

  static final String CAUSES = "tenavu.problem.causes";
  static final String OMITTED = "tenavu.problem.causes_omitted";
  private static final int MAX_CAUSES = 20;
  private static final Set<String> CAUSE_MEMBERS =
      Set.of("type", "title", "status", "detail", "code", "origin", "route", "referenceId", "upstreamCode");
  /** The schema's pattern for a cause's upstreamCode. */
  private static final Pattern UPSTREAM_CODE = Pattern.compile("[A-Za-z0-9_]{1,80}");
  /** A problem that was given and gives nothing. */
  private static final Problem NOTHING = new Problem(Map.of(), null);

  /**
   * The problem of an event at {@code tracePoint}; null when none is given, and on any other trace
   * point than error, where it is ignored with a warning and not read.
   */
  static Problem of(String tracePoint, ContentReader.Source given, Warnings warnings) {
    // A null typed as JSON arrives as the text "null".
    if (given == null || given.value() == null || "null".equals(given.value())) {
      return null;
    }
    if (!TracePoints.ERROR.equals(tracePoint)) {
      warnings.warn("problem", "point", "problem is ignored: it is used only on tracePoint error");
      return null;
    }
    try {
      Object value = given.value() instanceof Map<?, ?> map
          ? map
          : DataPolicy.parseJson(ContentReader.text(given));
      if (value == null) {
        return null;
      }
      if (value instanceof Map<?, ?> body) {
        return read(body, warnings);
      }
      warnings.warn("problem", "value", "problem is left out: it is not an object");
    } catch (ContentReader.NotRead e) {
      warnings.warn("problem", "not-read", "problem " + e.getMessage() + ": it is left out");
    } catch (IOException | RuntimeException | StackOverflowError e) {
      // The class only: the message can quote the value.
      warnings.warn("problem", "unreadable",
          "problem is left out: it could not be read as JSON (" + e.getClass().getName() + ")");
    }
    return NOTHING;
  }

  /** The severity of the event: that of the status when there is one, else the one given. */
  Severity severity(Severity given) {
    if (status == null) {
      return given;
    }
    return status >= 500 ? Severity.ERROR : Severity.WARN;
  }

  private static Problem read(Map<?, ?> body, Warnings warnings) {
    Map<String, Object> fields = new LinkedHashMap<>();
    member(body, "type", body.get("type") instanceof CharSequence text ? text.toString() : null,
        "tenavu.problem.type", fields, warnings);
    member(body, "code", text(body.get("code")), "tenavu.problem.code", fields, warnings);
    member(body, "origin", text(body.get("origin")), "tenavu.problem.origin", fields, warnings);
    Object causes = body.get("causes");
    List<Map<String, Object>> usable = causes == null ? null : causes(causes);
    if (causes != null && usable == null) {
      rejected("causes", warnings);
    } else {
      if (usable != null) {
        fields.put(CAUSES, usable);
      }
      Integer omitted = whole(body.get("causes_omitted"));
      member(body, "causes_omitted", omitted != null && omitted > 0 ? omitted : null, OMITTED, fields, warnings);
    }
    Integer status = whole(body.get("status"));
    if (status != null && (status < 400 || status > 599)) {
      status = null;
    }
    if (status == null && body.get("status") != null) {
      rejected("status", warnings);
    }
    return new Problem(fields, status);
  }

  private static void member(Map<?, ?> body, String name, Object value, String field, Map<String, Object> fields,
      Warnings warnings) {
    if (value != null) {
      fields.put(field, value);
    } else if (body.get(name) != null) {
      rejected(name, warnings);
    }
  }

  private static void rejected(String member, Warnings warnings) {
    warnings.warn("problem", member, "the member " + member + " of problem is left out: the event schema rejects it");
  }

  /** The causes as the event takes them, judged whole; null when the schema rejects them. */
  private static List<Map<String, Object>> causes(Object value) {
    if (!(value instanceof List<?> list) || list.isEmpty() || list.size() > MAX_CAUSES) {
      return null;
    }
    List<Map<String, Object>> causes = new ArrayList<>(list.size());
    for (Object item : list) {
      if (!(item instanceof Map<?, ?> cause) || !CAUSE_MEMBERS.containsAll(cause.keySet())
          || !(uri(cause.get("type")) && cause.get("title") instanceof CharSequence)) {
        return null;
      }
      Integer status = whole(cause.get("status"));
      if (status == null || status < 400 || status > 599 || status == 408) {
        return null;
      }
      Map<String, Object> kept = new LinkedHashMap<>();
      for (Map.Entry<?, ?> member : cause.entrySet()) {
        String name = (String) member.getKey();
        Object given = member.getValue();
        Object usable = switch (name) {
          case "status" -> status;
          case "route" -> whole(given) != null && whole(given) >= 0 ? whole(given) : null;
          case "code", "origin", "referenceId" -> text(given);
          case "upstreamCode" -> given instanceof CharSequence chars && UPSTREAM_CODE.matcher(chars).matches()
              ? chars.toString()
              : null;
          default -> given instanceof CharSequence chars ? chars.toString() : null;
        };
        if (usable == null) {
          return null;
        }
        kept.put(name, usable);
      }
      causes.add(kept);
    }
    return causes;
  }

  private static boolean uri(Object value) {
    if (!(value instanceof CharSequence chars)) {
      return false;
    }
    try {
      return new URI(chars.toString()).isAbsolute();
    } catch (URISyntaxException e) {
      return false;
    }
  }

  private static String text(Object value) {
    return value instanceof CharSequence chars && chars.length() > 0 ? chars.toString() : null;
  }

  /** The value as an int when it is a whole number; null otherwise. */
  private static Integer whole(Object value) {
    if (!(value instanceof Number number)) {
      return null;
    }
    try {
      return new BigDecimal(number.toString()).intValueExact();
    } catch (NumberFormatException | ArithmeticException e) {
      return null;
    }
  }
}
