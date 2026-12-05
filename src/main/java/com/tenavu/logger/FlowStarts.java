/*
 * The start of every flow in progress, to give server.end and consumer.end their duration, and
 * beside it what the execution did, for its summary (contract section 1, "Summary"). Why: the SDK
 * gives an operation no timer, so server.start and consumer.start put a monotonic time under the
 * Mule event id and the end takes it. A bounded, access-ordered map: an end that never comes
 * cannot leak; the eldest start is dropped and the application's first drop warns. A summary is
 * recorded under the outermost start of the event, so that a start written in a referenced flow
 * does not split it; the stages and calls held by all executions have a bound of their own, and
 * at it the record of the eldest execution is dropped, with one warning. An execution has one
 * summary: once carried or dropped, no start of it records or carries another, one made before
 * included; the execution is the id of its source's event, and the last DONE_LIMIT of those are
 * remembered. With tenavu.summary.enabled=false none of this is kept. What can go wrong: a start
 * or a record of an execution that comes after DONE_LIMIT others had their summary can begin one
 * of part of it.
 */
package com.tenavu.logger;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** Starts by Mule event id. */
final class FlowStarts {

  static final int LIMIT = 10_000;
  /** The stages and calls held across all executions. */
  static final int ENTRIES = 20_000;
  /** The last executions, by the id of their source's event, that have no summary any more. */
  static final int DONE_LIMIT = 1_000;

  /**
   * What an end takes: the duration, null when no start is held; whether this end carries the
   * execution's summary; and what was recorded for it, null when nothing was.
   */
  record Ended(Long durationMs, boolean carries, Summary summary) {
    static final Ended NONE = new Ended(null, false, null);
  }

  private static final class Start {
    /** The id of the source's event. */
    private final String execution;
    private long at;
    private Summary summary;

    private Start(String execution) {
      this.execution = execution;
    }
  }

  private final LongSupplier clock;
  /** tenavu.summary.enabled; one for the application, as this object is. */
  private volatile boolean summaries = true;
  /** Whether any start is held: read without the lock, so that with none there is nothing to wait for. */
  private volatile boolean any;
  private final boolean[] dropped = new boolean[1];
  private boolean warned;
  private boolean warnedEntries;
  private int held;
  /** The starts with a record, the eldest record first. */
  private final Set<Start> recorded = new LinkedHashSet<>();
  private final Map<String, Boolean> done = new LinkedHashMap<>() {
    private static final long serialVersionUID = 1L;

    @Override
    protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
      return size() > DONE_LIMIT;
    }
  };
  private final Map<String, Start> starts = new LinkedHashMap<>(256, 0.75f, true) {
    private static final long serialVersionUID = 1L;

    @Override
    protected boolean removeEldestEntry(Map.Entry<String, Start> eldest) {
      boolean full = size() > LIMIT;
      if (full) {
        dropped[0] = true;
        drop(eldest.getKey(), eldest.getValue());
      }
      return full;
    }
  };

  FlowStarts(LongSupplier clock) {
    this.clock = clock;
  }

  /** Sets tenavu.summary.enabled, at deployment. */
  void summaries(boolean enabled) {
    summaries = enabled;
  }

  /** Records the start of the event; one it already has takes the new time and keeps its record. */
  void start(String eventId, Warnings warnings) {
    if (eventId == null) {
      return;
    }
    boolean first = false;
    synchronized (this) {
      Start start = starts.get(eventId);
      if (start == null) {
        start = new Start(summaries ? root(eventId) : eventId);
        start.at = clock.getAsLong();
        starts.put(eventId, start);
        any = true;
      } else {
        start.at = clock.getAsLong();
      }
      if (dropped[0]) {
        dropped[0] = false;
        first = !warned;
        warned = true;
      }
    }
    if (first) {
      warnings.warn("tracePoint", "starts-full",
          "the map of flow starts is full (" + LIMIT + "): the eldest start is dropped, and its end has no duration");
    }
  }

  /** Forgets the start of the event and returns the milliseconds since it; null when there is none. */
  Long end(String eventId) {
    return take(eventId).durationMs();
  }

  /**
   * Forgets the start of the event and returns what its end carries. A flow reached by flow-ref
   * runs under a child of the event whose id is the parent's followed by {@code _<digits>}
   * (observed on CE 4.9.0; an error handler keeps its flow's id), so an id with no start of its own
   * is looked up again without its last such suffix, nearest ancestor first. A start written in a
   * referenced flow is not found by an end in its caller. The summary is the one under the
   * outermost start, and the first end with a duration takes it.
   */
  synchronized Ended take(String eventId) {
    boolean enabled = summaries;
    String nearestId = null;
    Start nearest = null;
    Start outermost = null;
    for (String key = eventId; key != null; key = parent(key)) {
      Start start = starts.get(key);
      if (start != null) {
        if (nearest == null) {
          nearestId = key;
          nearest = start;
        }
        outermost = start;
        if (!enabled) {
          break;
        }
      }
    }
    if (nearest == null) {
      return Ended.NONE;
    }
    starts.remove(nearestId);
    any = !starts.isEmpty();
    Long duration = TimeUnit.NANOSECONDS.toMillis(clock.getAsLong() - nearest.at);
    if (!enabled) {
      return new Ended(duration, false, null);
    }
    boolean carries = !done.containsKey(outermost.execution);
    Summary summary = carries ? outermost.summary : null;
    close(outermost);
    release(nearest);
    return new Ended(duration, carries, summary);
  }

  /** Records a stage, as given, in the summary of the event's execution. */
  void stage(String eventId, String stage, Warnings warnings) {
    if (stage != null && !stage.isEmpty()) {
      record(eventId, summary -> summary.stage(stage), warnings);
    }
  }

  /** Records a call's entry (Summary.entry) in the summary of the event's execution. */
  void call(String eventId, Map<String, Object> entry, Warnings warnings) {
    record(eventId, summary -> summary.call(entry), warnings);
  }

  /** Whether a stage or a call of this event would be recorded. */
  boolean recording(String eventId) {
    if (idle()) {
      return false;
    }
    synchronized (this) {
      Start start = outermost(eventId);
      return start != null && !done.containsKey(start.execution);
    }
  }

  /** The execution of the event has no summary: something of it could not be recorded. */
  void lose(String eventId) {
    if (idle()) {
      return;
    }
    synchronized (this) {
      Start start = outermost(eventId);
      if (start != null) {
        close(start);
      }
    }
  }

  /** Nothing to record into: said without the lock, which every stage and call would else take. */
  private boolean idle() {
    return !summaries || !any;
  }

  private void record(String eventId, Consumer<Summary> change, Warnings warnings) {
    if (idle()) {
      return;
    }
    boolean first = false;
    synchronized (this) {
      Start start = outermost(eventId);
      if (start == null || done.containsKey(start.execution)) {
        return;
      }
      if (start.summary == null) {
        start.summary = new Summary();
        recorded.add(start);
      }
      int before = start.summary.size();
      change.accept(start.summary);
      held += start.summary.size() - before;
      while (held > ENTRIES && !recorded.isEmpty()) {
        close(recorded.iterator().next());
        first = !warnedEntries;
        warnedEntries = true;
      }
    }
    if (first) {
      warnings.warn("summary", "full", "more than " + ENTRIES + " stages and calls are held for the summaries: "
          + "the record of the eldest execution is dropped, and it has no summary");
    }
  }

  private Start outermost(String eventId) {
    Start outermost = null;
    for (String key = eventId; key != null; key = parent(key)) {
      Start start = starts.get(key);
      if (start != null) {
        outermost = start;
      }
    }
    return outermost;
  }

  /**
   * The start the full map drops. It ends its execution's summary when its record goes with it,
   * or when no start of an outer event is held, which would have kept the record.
   */
  private void drop(String eventId, Start start) {
    if (!summaries) {
      return;
    }
    boolean outer = false;
    for (String key = parent(eventId); key != null && !outer; key = parent(key)) {
      // containsKey: a look that does not change the order of the map.
      outer = starts.containsKey(key);
    }
    if (start.summary != null || !outer) {
      close(start);
    }
  }

  /** The execution of this start has had its summary, or never will. */
  private void close(Start start) {
    release(start);
    done.put(start.execution, Boolean.TRUE);
  }

  private void release(Start start) {
    if (start.summary != null) {
      held -= start.summary.size();
      recorded.remove(start);
      start.summary = null;
    }
  }

  /** The id of the source's event: without any such suffix. */
  private static String root(String eventId) {
    String root = eventId;
    for (String key = parent(root); key != null; key = parent(key)) {
      root = key;
    }
    return root;
  }

  /** The id without its last {@code _<digits>}; null when it has none. */
  static String parent(String eventId) {
    int underscore = eventId.lastIndexOf('_');
    if (underscore < 1 || underscore == eventId.length() - 1) {
      return null;
    }
    for (int i = underscore + 1; i < eventId.length(); i++) {
      if (eventId.charAt(i) < '0' || eventId.charAt(i) > '9') {
        return null;
      }
    }
    return eventId.substring(0, underscore);
  }

  /** For tests: how many starts are held. */
  synchronized int size() {
    return starts.size();
  }

  /** For tests: how many executions are remembered as done. */
  synchronized int done() {
    return done.size();
  }

  /** For tests: how many stages and calls are held. */
  synchronized int held() {
    return held;
  }
}
