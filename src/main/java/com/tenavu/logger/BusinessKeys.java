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

/** Business keys by Mule event id. */
final class BusinessKeys {

  static final int LIMIT = 10_000;
  static final int ENDED_LIMIT = 1_000;

  private final Map<String, String> live = bounded(LIMIT, true);
  private final Map<String, String> ended = bounded(ENDED_LIMIT, false);
  private boolean dropped;
  private boolean warned;

  private Map<String, String> bounded(int limit, boolean inProgress) {
    return new LinkedHashMap<>(16, 0.75f, inProgress) {
      private static final long serialVersionUID = 1L;

      @Override
      protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
        boolean full = size() > limit;
        dropped |= full && inProgress;
        return full;
      }
    };
  }

  /** Holds the key under this event id, replacing what it held; null removes it. */
  void put(String eventId, String key, Warnings warnings) {
    if (eventId == null) {
      return;
    }
    boolean first = false;
    synchronized (this) {
      ended.remove(eventId);
      if (key == null) {
        live.remove(eventId);
      } else {
        live.put(eventId, key);
        if (dropped && !warned) {
          warned = true;
          first = true;
        }
      }
    }
    if (first) {
      warnings.warn(BusinessKey.FIELD, "keys-full", "the map of business keys is full (" + LIMIT
          + "): the least recently used key is dropped, and its later events have none");
    }
  }

  /** The key of the event or of its nearest ancestor that has one; null when none does. */
  synchronized String find(String eventId) {
    if (live.isEmpty() && ended.isEmpty()) {
      return null;
    }
    for (String id = eventId; id != null; id = FlowStarts.parent(id)) {
      String key = live.get(id);
      if (key == null) {
        key = ended.get(id);
      }
      if (key != null) {
        return key;
      }
    }
    return null;
  }

  /**
   * The key the ending event carries, as {@link #find}; the nearest key still in progress, the
   * event's own or an ancestor's, is then counted as ended, as the flow duration takes its start.
   */
  synchronized String end(String eventId) {
    String carried = find(eventId);
    for (String id = eventId; id != null; id = FlowStarts.parent(id)) {
      String key = live.remove(id);
      if (key != null) {
        ended.put(id, key);
        break;
      }
    }
    return carried;
  }

  /** For tests: how many executions in progress and ended hold a key. */
  synchronized int size() {
    return live.size();
  }

  synchronized int endedSize() {
    return ended.size();
  }
}
