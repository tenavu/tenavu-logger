/*
 * What one execution did, for tenavu.summary on its end (contract section 1, "Summary"): the
 * record of its stages and calls with their limits, the error of the end, and the order of the
 * drops for size. Why plain Java: the contract's vectors run on it. The values are held as given;
 * the data policy masks them once, when the end is built (section 2). Of an error only its type and
 * places are held, those of the last "error" event the execution logged, for an end that is given
 * none: never its message, description or stack trace. FlowStarts holds one record for each execution, under its own lock. What can go wrong:
 * an error object that cannot be read throws, and the caller leaves the summary out.
 */
package com.tenavu.logger;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.mule.runtime.api.message.Error;
import org.mule.runtime.api.message.ErrorType;

/** The record of one execution. */
final class Summary {

  static final String FIELD = "tenavu.summary";

  static final int STAGES = 20;
  static final int CALLS = 20;
  static final int CAUSES = 5;
  /** The code points a path may have, and any other string. */
  static final int PATH_LIMIT = 256;
  static final int TEXT_LIMIT = 64;
  /** The size steps of the summary, the last one the whole of it. */
  static final int DROPS = 5;

  private static final String ERROR_TYPE = "error.type";
  private static final String COMPONENT = "tenavu.component.path";
  private static final String FILE = "code.file.path";
  /** The fields of a call's entry that its own derived fields give. */
  private static final List<String> FROM_THE_CALL = List.of("tenavu.connector", "server.service.name",
      "http.response.status_code", "db.response.status_code", "rpc.status_code", COMPONENT, FILE,
      "code.line.number");

  private final List<String> stages = new ArrayList<>();
  private final List<Map<String, Object>> calls = new ArrayList<>();
  private int stagesOmitted;
  private int callsOmitted;
  /** The error of the last error event the execution logged, as described; null when none. */
  private Map<String, Object> logged;
  /** The stage before, as given, to count a repeat once; of a long one only its digest is kept. */
  private String last;
  private boolean lastTooLong;

  /** A stage ready to be recorded: itself, or the digest of one too long to be kept. */
  record Stage(String kept, boolean tooLong) {

    /** Null for no stage. A long one is read whole, so this is done before any lock is taken. */
    static Stage of(String stage) {
      if (stage == null || stage.isEmpty()) {
        return null;
      }
      boolean tooLong = longer(stage, TEXT_LIMIT);
      return new Stage(tooLong ? digest(stage) : stage, tooLong);
    }
  }

  /** Records a stage as given. */
  void stage(String stage) {
    Stage ready = Stage.of(stage);
    if (ready != null) {
      add(ready);
    }
  }

  void add(Stage stage) {
    if (stage.tooLong() == lastTooLong && stage.kept().equals(last)) {
      return;
    }
    last = stage.kept();
    lastTooLong = stage.tooLong();
    if (stage.tooLong() || stages.size() >= STAGES) {
      stagesOmitted++;
    } else {
      stages.add(stage.kept());
    }
  }

  /** Stands for a long stage, whatever its size: SHA-256 of its chars as they are. */
  private static String digest(String stage) {
    try {
      MessageDigest sha = MessageDigest.getInstance("SHA-256");
      for (int i = 0; i < stage.length(); i++) {
        char c = stage.charAt(i);
        sha.update((byte) (c >> 8));
        sha.update((byte) c);
      }
      return HexFormat.of().formatHex(sha.digest());
    } catch (NoSuchAlgorithmException e) {
      // Every Java platform has SHA-256.
      throw new IllegalStateException(e);
    }
  }

  /** Records the entry of a call that finished; past the limit a failed one is the one kept. */
  void call(Map<String, Object> given) {
    add(limited(given));
  }

  /** Records an entry already within the limits of its strings (limited). */
  void add(Map<String, Object> entry) {
    if (entry.isEmpty()) {
      return;
    }
    if (calls.size() < CALLS) {
      calls.add(entry);
      return;
    }
    callsOmitted++;
    if (entry.containsKey(ERROR_TYPE)) {
      for (int i = calls.size() - 1; i >= 0; i--) {
        if (!calls.get(i).containsKey(ERROR_TYPE)) {
          calls.remove(i);
          calls.add(entry);
          return;
        }
      }
    }
  }

  /** Records the description of an error the execution logged (describe); an empty one is none. */
  void logged(Map<String, Object> described) {
    if (!described.isEmpty()) {
      logged = described;
    }
  }

  /** The stages, calls and error held, for the bound across executions. */
  int size() {
    return stages.size() + calls.size() + (logged == null ? 0 : 1);
  }

  /** The entry of a call: what it takes from the call's fields, its duration and its error type. */
  static Map<String, Object> entry(Map<String, Object> fields, Long durationMs, String errorType) {
    Map<String, Object> entry = new LinkedHashMap<>();
    for (String key : FROM_THE_CALL) {
      put(entry, key, fields.get(key));
    }
    put(entry, "tenavu.duration_ms", durationMs);
    put(entry, ERROR_TYPE, errorType);
    return entry;
  }

  /**
   * tenavu.summary before the data policy, of what was recorded (null for nothing) and the error
   * the end is given (anything but a Mule error is none); null when there is nothing to say.
   */
  static Map<String, Object> of(Summary recorded, Object error, Function<String, TracePointFields.Place> places) {
    Map<String, Object> summary = new LinkedHashMap<>();
    if (recorded != null) {
      if (!recorded.stages.isEmpty()) {
        summary.put("stages", new ArrayList<>(recorded.stages));
      }
      if (recorded.stagesOmitted > 0) {
        summary.put("stages_omitted", recorded.stagesOmitted);
      }
      if (!recorded.calls.isEmpty()) {
        summary.put("calls", new ArrayList<>(recorded.calls));
      }
      if (recorded.callsOmitted > 0) {
        summary.put("calls_omitted", recorded.callsOmitted);
      }
    }
    if (error instanceof Error given) {
      Map<String, Object> described = describe(given, places);
      if (!described.isEmpty()) {
        summary.put("error", described);
      }
    } else if (recorded != null && recorded.logged != null) {
      summary.put("error", recorded.logged);
    }
    return summary.isEmpty() ? null : summary;
  }

  /** The error's type and place, and those of its child errors, depth first, a child before its own. */
  static Map<String, Object> describe(Error error, Function<String, TracePointFields.Place> places) {
    Map<String, Object> described = described(error, places);
    List<Map<String, Object>> causes = new ArrayList<>();
    int omitted = 0;
    Set<Error> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    seen.add(error);
    Deque<Error> next = new ArrayDeque<>();
    children(error, next);
    while (!next.isEmpty()) {
      Error child = next.pop();
      if (!seen.add(child)) {
        continue;
      }
      Map<String, Object> cause = described(child, places);
      if (!cause.isEmpty()) {
        if (causes.size() < CAUSES) {
          causes.add(cause);
        } else {
          omitted++;
        }
      }
      children(child, next);
    }
    if (!causes.isEmpty()) {
      described.put("causes", causes);
    }
    if (omitted > 0) {
      described.put("causes_omitted", omitted);
    }
    return described;
  }

  /** Puts the children in front of what is still to be visited, in their order. */
  private static void children(Error error, Deque<Error> next) {
    List<Error> children = error.getChildErrors();
    if (children != null) {
      for (int i = children.size() - 1; i >= 0; i--) {
        if (children.get(i) != null) {
          next.push(children.get(i));
        }
      }
    }
  }

  /** error.type and the failing processor's location, each left out when not known. */
  private static Map<String, Object> described(Error error, Function<String, TracePointFields.Place> places) {
    Map<String, Object> fields = new LinkedHashMap<>();
    ErrorType type = error.getErrorType();
    if (type != null) {
      fields.put(ERROR_TYPE, type.getNamespace() + ":" + type.getIdentifier());
    }
    TracePointFields.place(error, places, fields);
    return limited(fields);
  }

  /** Without the strings over their limit: they are left out, never cut. */
  static Map<String, Object> limited(Map<String, Object> fields) {
    Map<String, Object> kept = new LinkedHashMap<>(fields);
    kept.entrySet().removeIf(field -> field.getValue() instanceof String text
        && longer(text, COMPONENT.equals(field.getKey()) || FILE.equals(field.getKey()) ? PATH_LIMIT : TEXT_LIMIT));
    return kept;
  }

  private static boolean longer(String text, int limit) {
    return text.length() > limit && text.codePointCount(0, text.length()) > limit;
  }

  /**
   * The summary, as masked, after the size step from 1 to {@link #DROPS}: the stages, the
   * successful calls, the other calls, the error's causes, then the whole of it (null). What is
   * dropped is counted. The summary itself is returned when the step has nothing to drop.
   */
  static Map<String, Object> drop(Map<String, Object> summary, int step) {
    Map<String, Object> next = new LinkedHashMap<>(summary);
    switch (step) {
      case 1 -> {
        if (next.remove("stages") instanceof List<?> stages) {
          count(next, "stages_omitted", stages.size());
          return next;
        }
      }
      case 2, 3 -> {
        if (next.get("calls") instanceof List<?> calls) {
          // Step 2 keeps the failed ones; step 3 keeps none.
          List<?> kept = step == 2
              ? calls.stream().filter(call -> call instanceof Map<?, ?> map && map.containsKey(ERROR_TYPE)).toList()
              : List.of();
          if (kept.size() < calls.size()) {
            if (kept.isEmpty()) {
              next.remove("calls");
            } else {
              next.put("calls", kept);
            }
            count(next, "calls_omitted", calls.size() - kept.size());
            return next;
          }
        }
      }
      case 4 -> {
        if (next.get("error") instanceof Map<?, ?> error && error.get("causes") instanceof List<?> causes) {
          Map<String, Object> without = new LinkedHashMap<>();
          error.forEach((key, value) -> without.put((String) key, value));
          without.remove("causes");
          count(without, "causes_omitted", causes.size());
          next.put("error", without);
          return next;
        }
      }
      default -> {
        return null;
      }
    }
    return summary;
  }

  private static void count(Map<String, Object> map, String key, int more) {
    map.put(key, more + (map.get(key) instanceof Number before ? before.intValue() : 0));
  }

  private static void put(Map<String, Object> map, String key, Object value) {
    if (value != null) {
      map.put(key, value);
    }
  }
}
