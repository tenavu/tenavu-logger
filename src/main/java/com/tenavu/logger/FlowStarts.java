/*
 * The start of every flow in progress, to give server.end and consumer.end their duration.
 * Why: the SDK gives an operation no timer, so server.start and consumer.start put a monotonic
 * time under the Mule event id and the end takes it. A bounded, access-ordered map: an end that
 * never comes cannot leak; the eldest start is dropped and the application's first drop warns.
 */
package com.tenavu.logger;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/** Starts by Mule event id. */
final class FlowStarts {

  static final int LIMIT = 10_000;

  private final LongSupplier clock;
  private final boolean[] dropped = new boolean[1];
  private boolean warned;
  private final Map<String, Long> starts = new LinkedHashMap<>(256, 0.75f, true) {
    private static final long serialVersionUID = 1L;

    @Override
    protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
      boolean full = size() > LIMIT;
      dropped[0] |= full;
      return full;
    }
  };

  FlowStarts(LongSupplier clock) {
    this.clock = clock;
  }

  /** Records the start of the event, replacing one it already has. */
  void start(String eventId, Warnings warnings) {
    if (eventId == null) {
      return;
    }
    boolean first = false;
    synchronized (this) {
      starts.put(eventId, clock.getAsLong());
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
    if (eventId == null) {
      return null;
    }
    Long start;
    synchronized (this) {
      start = starts.remove(eventId);
    }
    return start == null ? null : TimeUnit.NANOSECONDS.toMillis(clock.getAsLong() - start);
  }

  /** For tests: how many starts are held. */
  synchronized int size() {
    return starts.size();
  }
}
