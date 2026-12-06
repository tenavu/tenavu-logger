/*
 * The business key of every execution that has one, by Mule event id (design.md, "State of an
 * execution"). Why: later events of the execution carry it, and the SDK gives an operation
 * nothing that lives as long as the event. Two bounded maps: the executions in progress, and,
 * apart from them, the last ended ones, so that an async block still finds its key and an ended
 * execution never pushes out one in progress. What can go wrong: past the limit the least
 * recently used key is dropped, with one warning, and the later events of that execution have
 * none.
 */
package com.tenavu.logger;

import java.util.LinkedHashMap;
import java.util.Map;

/** Business keys, and the client marks of a debug session, by Mule event id. */
final class BusinessKeys {

  static final int LIMIT = 10_000;
  static final int ENDED_LIMIT = 1_000;

  /** What one event id holds: the key, the client id a debug session marked it with, or both. */
  private static final class Held {
    private String key;
    private String client;
  }

  private final Map<String, Held> live = bounded(LIMIT, true);
  private final Map<String, Held> ended = bounded(ENDED_LIMIT, false);
  private boolean dropped;
  private boolean warned;

  private Map<String, Held> bounded(int limit, boolean inProgress) {
    return new LinkedHashMap<>(16, 0.75f, inProgress) {
      private static final long serialVersionUID = 1L;

      @Override
      protected boolean removeEldestEntry(Map.Entry<String, Held> eldest) {
        boolean full = size() > limit;
        dropped |= full && inProgress;
        return full;
      }
    };
  }

  /** Holds the key under this event id, as an execution in progress, replacing what it held. */
  void put(String eventId, String key, Warnings warnings) {
    hold(eventId, held -> held.key = key, warnings);
  }

  /**
   * Holds the client id a debug session marked this execution with, beside its key, in the same
   * bounded memory: when the entry is evicted the later events are not matched by it.
   */
  void mark(String eventId, String client, Warnings warnings) {
    hold(eventId, held -> held.client = client, warnings);
  }

  private void hold(String eventId, java.util.function.Consumer<Held> change, Warnings warnings) {
    if (eventId == null) {
      return;
    }
    boolean first = false;
    synchronized (this) {
      Held held = live.get(eventId);
      if (held == null) {
        held = ended.remove(eventId);
      }
      if (held == null) {
        held = new Held();
      }
      change.accept(held);
      live.put(eventId, held);
      if (dropped && !warned) {
        warned = true;
        first = true;
      }
    }
    if (first) {
      warnings.warn(BusinessKey.FIELD, "keys-full", "the map of business keys and client marks is full ("
          + LIMIT + "): the least recently used entry is dropped, and its later events have no key or mark");
    }
  }

  /** The key of the event or of its nearest ancestor that has one; null when none does. */
  synchronized String find(String eventId) {
    if (live.isEmpty() && ended.isEmpty()) {
      return null;
    }
    for (String id = eventId; id != null; id = FlowStarts.parent(id)) {
      Held held = live.get(id);
      if (held == null || held.key == null) {
        held = ended.get(id);
      }
      if (held != null && held.key != null) {
        return held.key;
      }
    }
    return null;
  }

  /** The client id the event's execution was marked with, or its nearest ancestor; null when none. */
  synchronized String client(String eventId) {
    if (live.isEmpty() && ended.isEmpty()) {
      return null;
    }
    for (String id = eventId; id != null; id = FlowStarts.parent(id)) {
      Held held = live.get(id);
      if (held == null || held.client == null) {
        held = ended.get(id);
      }
      if (held != null && held.client != null) {
        return held.client;
      }
    }
    return null;
  }

  /**
   * The key the ending event carries, as {@link #find}; the nearest key still in progress, the
   * event's own or an ancestor's, is then counted as ended, as the flow duration takes its start,
   * and so is every mark-only entry nearer to the event, which ends with the same execution. With
   * no key in progress, the nearest mark is.
   */
  synchronized String end(String eventId) {
    String carried = find(eventId);
    java.util.List<String> chain = new java.util.ArrayList<>(2);
    String moved = null;
    for (String id = eventId; id != null; id = FlowStarts.parent(id)) {
      Held held = live.get(id);
      if (held != null) {
        chain.add(id);
        if (held.key != null) {
          moved = id;
          break;
        }
      }
    }
    // A key in progress takes the marks nearer than it along; with none, the nearest mark leaves alone.
    java.util.List<String> leaving = moved != null ? chain : chain.isEmpty() ? chain : chain.subList(0, 1);
    for (String id : leaving) {
      ended.put(id, live.remove(id));
    }
    return carried;
  }

  /** For tests: how many executions in progress and ended hold a key or a mark. */
  synchronized int size() {
    return live.size();
  }

  synchronized int endedSize() {
    return ended.size();
  }
}
