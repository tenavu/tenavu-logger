/*
 * One masking call over a tree of values. Why: rules, paths and the cycle guard belong to a
 * call, while the policy is shared; one instance is used by one thread and then dropped.
 */
package com.tenavu.logger.internal.policy;

import com.tenavu.logger.internal.policy.Rules.Action;
import com.tenavu.logger.internal.policy.Rules.FieldRule;
import com.tenavu.logger.internal.policy.Rules.PathRule;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Contract section 2: "Which rule wins", "Modes", "Strict mode", "Floor detectors on keys",
 * "Values outside content and payload", "The summary" and "When masking fails". Never changes its
 * input.
 */
final class Masking {

  private static final Logger LOG = LoggerFactory.getLogger(Masking.class);
  private static final String REDACTED = TextMasker.REDACTED;
  private static final int MAX_PATHS = 50;
  /** Deeper structures fail closed instead of exhausting the stack. */
  private static final int MAX_DEPTH = 256;
  /** A number whose plain form would be longer is not worth writing and fails closed. */
  private static final int MAX_NUMBER_DIGITS = 1000;
  /** More digits than a double holds exactly. */
  private static final int EXACT_DOUBLE_DIGITS = 15;
  /** The characters a key may have to be written in a path. */
  private static final Pattern PATH_KEY = Pattern.compile("[A-Za-z0-9_-]+");
  /** Stands for "this field disappears". */
  private static final Object REMOVED = new Object();

  private static final String USER_ID = "user.id";
  private static final String MASKED_FIELDS = "tenavu.masked_fields";
  private static final String SUMMARY = "tenavu.summary";
  private static final String PROBLEM_CAUSES = "tenavu.problem.causes";
  private static final String UPSTREAM_CODE = "upstreamCode";
  /** The members of a cause the contract does not mask (section 3, "In the log").
   * "route" is an integer, the index of the composite's route, which the connector reads. */
  private static final Set<String> CAUSE_PASSES = Set.of("type", "status", "route");
  /** The patterns the event schema gives a summary's connector and error type, at most 64 long. */
  private static final Pattern CONNECTOR = Pattern.compile("[a-z][a-z0-9-]{0,63}");
  private static final Pattern ERROR_TYPE = Pattern.compile("[A-Z][A-Z0-9_-]*:[A-Z][A-Z0-9_]*");
  private static final int ERROR_TYPE_LIMIT = 64;
  /** Exact keys: any other key, "service." and "severity_" ones too, is masked. */
  private static final Set<String> ENVELOPE = Set.of(
      "timestamp", "severity_text", "severity_number", "trace_id", "span_id", "service.name",
      "service.version", "deployment.environment.name", "tenavu.contract.version",
      "tenavu.correlation_id", MASKED_FIELDS, "tenavu.truncated");

  private final Rules rules;
  private final TextMasker text;
  private final Set<String> paths = new LinkedHashSet<>();
  private final Set<Object> open = Collections.newSetFromMap(new IdentityHashMap<>());
  private final List<String> location = new ArrayList<>();

  Masking(Rules rules, TextMasker text) {
    this.rules = rules;
    this.text = text;
  }

  Masked section(Section section, Object value) {
    location.add(section.path());
    Object out = guarded(section.path(), () -> value(value, null, section.path(), false, false));
    return result(out == REMOVED ? null : out);
  }

  /** The masking of a whole input that could not even be read. */
  Masked unreadable(Section section, Throwable error) {
    failed(section.path(), error);
    return result(REDACTED);
  }

  private Masked result(Object value) {
    return new Masked(value, paths.stream().limit(MAX_PATHS).toList());
  }

  // ---- content and payload ----

  /** {@code path} is where this value is recorded; {@code frozen} keeps children on it. */
  private Object value(Object value, String key, String path, boolean frozen, boolean allowed) {
    if (key != null && Names.isFloor(key)) {
      paths.add(path);
      return REMOVED;
    }
    boolean allowedHere = allowed
        || (key != null && rules.allowedNames().contains(Names.normalise(key)))
        || rules.allowedPaths().stream().anyMatch(p -> p.matches(location));
    if (!allowedHere) {
      FieldRule rule = ruleFor(key);
      if (rule != null) {
        return apply(rule, value, path);
      }
    }
    if (value instanceof Map<?, ?> || value instanceof List<?>) {
      return container(value, path, frozen, allowedHere);
    }
    return scalar(value, path, allowedHere, rules.strict() && !allowedHere);
  }

  /** A path rule beats a name rule, and a {@code fields} rule beats a pack's names. */
  private FieldRule ruleFor(String key) {
    for (int i = rules.pathRules().size() - 1; i >= 0; i--) {
      PathRule candidate = rules.pathRules().get(i);
      if (candidate.path().matches(location)) {
        return candidate.rule();
      }
    }
    if (key == null) {
      return null;
    }
    String name = Names.normalise(key);
    FieldRule field = rules.fieldRules().get(name);
    return field != null ? field : rules.packNameRules().get(name);
  }

  /** A rule handles the whole value, objects and arrays included. */
  private Object apply(FieldRule rule, Object value, String path) {
    Action action = rule.action() != null ? rule.action() : rules.actionOf(rule.dataClass());
    paths.add(path);
    if (action == Action.REMOVE) {
      return REMOVED;
    }
    String form = stringForm(value);
    if (action == Action.REDACT || form == null) {
      return REDACTED;
    }
    String safe = text.withoutSecrets(form);
    if (action == Action.HASH) {
      return text.hash(safe);
    }
    // A PAN shows at most its last four digits: they are the last four of what the floor leaves.
    return TextMasker.last4(safe);
  }

  private static String stringForm(Object value) {
    if (value instanceof String string) {
      return string;
    }
    if (value instanceof Boolean bool) {
      return bool.toString();
    }
    BigDecimal number = exact(value);
    return number == null ? null : number.toPlainString();
  }

  private Object container(Object value, String path, boolean frozen, boolean allowed) {
    if (location.size() > MAX_DEPTH || !open.add(value)) {
      paths.add(path);
      return REDACTED;
    }
    try {
      if (value instanceof List<?> list) {
        List<Object> out = new ArrayList<>(list.size());
        String itemPath = frozen ? path : path + PathPattern.ITEM;
        for (Object item : list) {
          location.add(PathPattern.ITEM);
          Object masked = guarded(itemPath, () -> value(item, null, itemPath, frozen, allowed));
          location.remove(location.size() - 1);
          if (masked != REMOVED) {
            out.add(masked);
          }
        }
        return out;
      }
      return map((Map<?, ?>) value, path, frozen, allowed);
    } finally {
      open.remove(value);
    }
  }

  private Object map(Map<?, ?> map, String path, boolean frozen, boolean allowed) {
    if (!map.keySet().stream().allMatch(k -> k instanceof String)) {
      paths.add(path);
      return REDACTED;
    }
    Map<String, Object> out = new LinkedHashMap<>();
    for (Map.Entry<?, ?> entry : map.entrySet()) {
      String key = (String) entry.getKey();
      // A key is a string too: the floor runs on it, and a changed key is not written in a path.
      String written = guardedKey(path, key);
      boolean changed = !written.equals(key);
      boolean childFrozen = frozen || changed || !PATH_KEY.matcher(key).matches();
      String childPath = childFrozen ? path : path + "." + key;
      if (changed) {
        paths.add(path);
      }
      location.add(PathPattern.key(key));
      Object masked = guarded(childPath,
          () -> value(entry.getValue(), key, childPath, childFrozen, allowed));
      location.remove(location.size() - 1);
      if (masked != REMOVED) {
        out.put(written, masked);
      }
    }
    return out;
  }

  private String guardedKey(String path, String key) {
    return (String) guarded(path, () -> text.floor(key));
  }

  /** A string, number, boolean or null that no rule handled. */
  private Object scalar(Object value, String path, boolean allowed, boolean strict) {
    Object out;
    if (value == null || value instanceof Boolean) {
      out = value;
    } else if (value instanceof String string) {
      out = text.detect(string, allowed);
    } else {
      BigDecimal number = exact(value);
      if (number == null) {
        // Not exactly readable, or a type that is not accepted.
        paths.add(path);
        return REDACTED;
      }
      String plain = number.toPlainString();
      String masked = text.detect(plain, allowed);
      out = masked.equals(plain) ? number : masked;
    }
    if (strict) {
      paths.add(path);
      return REDACTED;
    }
    // Numbers compare by their exact form: an unchanged one is the normalised value, not a mask.
    boolean changed = value instanceof String ? !value.equals(out)
        : value instanceof Number && out instanceof String;
    if (changed) {
      paths.add(path);
    }
    return out;
  }

  /** The exact decimal value of a number, or null when it cannot be read exactly. */
  private static BigDecimal exact(Object value) {
    BigDecimal number;
    if (value instanceof BigDecimal decimal) {
      number = decimal;
    } else if (value instanceof BigInteger integer) {
      number = new BigDecimal(integer);
    } else if (value instanceof Long || value instanceof Integer || value instanceof Short
        || value instanceof Byte || value instanceof AtomicInteger || value instanceof AtomicLong) {
      number = BigDecimal.valueOf(((Number) value).longValue());
    } else if (value instanceof Double || value instanceof Float) {
      if (!Double.isFinite(((Number) value).doubleValue())) {
        return null;
      }
      number = new BigDecimal(value.toString());
      if (number.stripTrailingZeros().precision() > EXACT_DOUBLE_DIGITS) {
        return null;
      }
    } else {
      return null;
    }
    long digits = Math.max(number.precision(), Math.abs((long) number.scale()));
    return digits > MAX_NUMBER_DIGITS ? null : number;
  }

  // ---- values outside content and payload ----

  Masked attributes(Map<String, ?> attributes) {
    try {
      return result(topLevel(attributes));
    } catch (RuntimeException | StackOverflowError error) {
      // The map itself cannot be read: nothing of it can be returned.
      Warn.safely(LOG, "Masking failed on the attributes with {}: all are redacted", error.getClass().getName());
      return new Masked(REDACTED, List.of());
    }
  }

  private Map<String, Object> topLevel(Map<?, ?> attributes) {
    Map<String, Object> out = new LinkedHashMap<>();
    for (Map.Entry<?, ?> entry : attributes.entrySet()) {
      // A key that is not a string cannot be checked; it is dropped like one the floor changes.
      if (!(entry.getKey() instanceof String key)) {
        continue;
      }
      Object value = entry.getValue();
      // A key the floor would change is dropped with its value, and the key is not recorded.
      // This comes first: such a key is not recorded even when it also ends in a floor name.
      if (!unchangedByFloor(key)) {
        continue;
      }
      if (ENVELOPE.contains(key)) {
        out.put(key, envelope(key, value));
        continue;
      }
      // The whole key or any run of its last segments: "client.secret", "service.token" and
      // "com.acme.api.key" alike.
      if (endsInFloorName(key)) {
        paths.add(key);
        continue;
      }
      if (key.equals(USER_ID)) {
        paths.add(key);
        out.put(key, REDACTED);
        continue;
      }
      if (key.equals(SUMMARY) && value instanceof Map<?, ?> summary) {
        Map<String, Object> masked = summary(summary);
        if (masked != null) {
          out.put(key, masked);
        }
        continue;
      }
      if (key.equals(PROBLEM_CAUSES) && value instanceof List<?> causes) {
        out.put(key, guarded(key, () -> causes(causes)));
        continue;
      }
      out.put(key, guarded(key, () -> attribute(value, key)));
    }
    return out;
  }

  /** Whether the key, or a run of its last dot-separated segments, is a floor name. */
  private static boolean endsInFloorName(String key) {
    if (Names.isFloor(key)) {
      return true;
    }
    for (int dot = key.indexOf('.'); dot >= 0; dot = key.indexOf('.', dot + 1)) {
      if (Names.isFloor(key.substring(dot + 1))) {
        return true;
      }
    }
    return false;
  }

  /** An envelope field is one value of an accepted type; only the masked paths are a list. */
  private Object envelope(String key, Object value) {
    if (value == null || value instanceof String || value instanceof Boolean) {
      return value;
    }
    BigDecimal number = exact(value);
    if (number != null) {
      return number;
    }
    if (key.equals(MASKED_FIELDS) && value instanceof List<?> list
        && list.stream().allMatch(item -> item instanceof String)) {
      return new ArrayList<>(list);
    }
    paths.add(key);
    return REDACTED;
  }

  private boolean unchangedByFloor(String key) {
    try {
      return key.equals(text.floor(key));
    } catch (RuntimeException | StackOverflowError error) {
      // The key itself cannot go into a path or a log message.
      Warn.safely(LOG, "An attribute key could not be checked ({}): the attribute is removed", error.getClass().getName());
      return false;
    }
  }

  /** The floor and the detectors in effect; no allow, strict mode, fields or names. */
  private Object attribute(Object value, String path) {
    if (!(value instanceof List<?> list)) {
      return scalar(value, path, false, false);
    }
    List<Object> out = new ArrayList<>(list.size());
    boolean numberMasked = false;
    for (Object item : list) {
      Object masked = guarded(path, () -> scalar(item, path, false, false));
      numberMasked |= item instanceof Number && masked instanceof String;
      out.add(masked);
    }
    // An attribute array has one type, so a masked number redacts the whole of it.
    return numberMasked ? REDACTED : out;
  }

  // ---- the causes of a problem ----

  /** Whether the floor and the detectors in effect leave the text as it is; a failure counts as a change. */
  private boolean unchangedByDetectors(String value) {
    try {
      return value.equals(text.detect(value, false));
    } catch (RuntimeException | StackOverflowError error) {
      Warn.safely(LOG, "An upstreamCode could not be checked ({}): it is left out", error.getClass().getName());
      return false;
    }
  }

  /** Each string of each cause as a value outside content and payload; type and status pass. */
  private Object causes(List<?> causes) {
    List<Object> out = new ArrayList<>(causes.size());
    for (Object cause : causes) {
      Map<String, Object> masked = new LinkedHashMap<>();
      ((Map<?, ?>) cause).forEach((key, value) -> {
        if (UPSTREAM_CODE.equals(key)) {
          // Left out when a detector would change it, never masked (contract section 2).
          if (value instanceof String code && unchangedByDetectors(code)) {
            masked.put(UPSTREAM_CODE, code);
          }
        } else {
          masked.put((String) key, CAUSE_PASSES.contains(key)
              ? value
              : guarded(PROBLEM_CAUSES, () -> scalar(value, PROBLEM_CAUSES, false, false)));
        }
      });
      out.add(masked);
    }
    return out;
  }

  // ---- the summary ----

  /**
   * The floor and the detectors on each string and number, as outside content and payload; no
   * allow, strict mode, fields or names. One path for the whole of it. A summary that cannot be
   * masked is left out whole (null), and so is one left empty.
   */
  private Map<String, Object> summary(Map<?, ?> summary) {
    try {
      Map<String, Object> masked = summaryObject(summary);
      return masked.isEmpty() ? null : masked;
    } catch (RuntimeException | StackOverflowError error) {
      paths.remove(SUMMARY);
      Warn.safely(LOG, "Masking failed on the summary with {}: it is left out", error.getClass().getName());
      return null;
    }
  }

  /** The summary, an entry of calls or causes, or the error: what the event schema accepts of it. */
  private Map<String, Object> summaryObject(Map<?, ?> object) {
    Map<String, Object> out = new LinkedHashMap<>();
    for (Map.Entry<?, ?> entry : object.entrySet()) {
      String key = (String) entry.getKey();
      Object value = entry.getValue();
      if (value instanceof Map<?, ?> inner) {
        Map<String, Object> masked = summaryObject(inner);
        if (!masked.isEmpty()) {
          out.put(key, masked);
        }
      } else if (value instanceof List<?> list) {
        List<Object> items = new ArrayList<>(list.size());
        for (Object item : list) {
          if (item instanceof Map<?, ?> inner) {
            Map<String, Object> masked = summaryObject(inner);
            if (!masked.isEmpty()) {
              items.add(masked);
            }
          } else if (scalar(item, SUMMARY, false, false) instanceof String stage) {
            // The only list of strings: the stages, normalised after masking.
            String normalised = DataPolicy.processStage(stage);
            if (normalised != null) {
              items.add(normalised);
            }
          }
        }
        if (!items.isEmpty()) {
          out.put(key, items);
        }
      } else {
        Object masked = scalar(value, SUMMARY, false, false);
        if (accepted(key, masked)) {
          out.put(key, masked);
        }
      }
    }
    return out;
  }

  /** Whether the event schema takes the masked value: a masked number became a string. */
  private static boolean accepted(String key, Object value) {
    return switch (key) {
      case "tenavu.duration_ms" -> value instanceof BigDecimal number && number.signum() >= 0;
      case "code.line.number", "stages_omitted", "calls_omitted", "causes_omitted" ->
          value instanceof BigDecimal number && number.signum() > 0;
      case "http.response.status_code" -> value instanceof BigDecimal number
          && number.compareTo(BigDecimal.valueOf(100)) >= 0 && number.compareTo(BigDecimal.valueOf(599)) <= 0;
      case "tenavu.connector" -> value instanceof String name && CONNECTOR.matcher(name).matches();
      case "error.type" -> value instanceof String type && type.length() <= ERROR_TYPE_LIMIT
          && ERROR_TYPE.matcher(type).matches();
      default -> value instanceof String text && !text.isEmpty();
    };
  }

  // ---- failing closed ----

  private interface Step {
    Object run();
  }

  private Object guarded(String path, Step step) {
    int depth = location.size();
    try {
      return step.run();
    } catch (RuntimeException | StackOverflowError error) {
      // A pack pattern can overflow the stack; whatever failed is redacted, never passed on.
      while (location.size() > depth) {
        location.remove(location.size() - 1);
      }
      failed(path, error);
      return REDACTED;
    }
  }

  /** The path and the class of the error, never the value or a message that holds it. */
  private void failed(String path, Throwable error) {
    paths.add(path);
    Warn.safely(LOG, "Masking failed at {} with {}: the value is redacted", path, error.getClass().getName());
  }
}
