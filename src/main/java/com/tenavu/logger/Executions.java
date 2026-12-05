/*
 * The executions the automatic flow events trace, by Mule event id, from their start to their end
 * (design.md, "Flows"). Why: the operations must find the execution a hand-written point belongs
 * to, and the automatic start is held while the execution may still log its own. A bounded,
 * access-ordered map, as the flow starts: an execution that never ends cannot leak, and the start
 * the eldest one holds is written when it is dropped. What can go wrong: past the limit the
 * dropped execution has no automatic end; the first drop warns.
 */
package com.tenavu.logger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Traced executions by event id. */
final class Executions {

  static final int LIMIT = 10_000;

  /** One execution of a flow's source. The held start is written at most once. */
  static final class Execution {
    final String id;
    final String flow;
    /** Whether the flow, or what it references, can log its own start. */
    final boolean canLogStart;
    private Runnable held;
    private boolean endedByHand;
    private String router;

    Execution(String id, String flow, boolean canLogStart, Runnable start) {
      this.id = id;
      this.flow = flow;
      this.canLogStart = canLogStart;
      this.held = start;
    }

    /** Writes the automatic start unless it was written or cancelled; no other call overtakes it. */
    synchronized void writeStart() {
      Runnable start = held;
      held = null;
      if (start != null) {
        start.run();
      }
    }

    /** The execution logs its own start. */
    synchronized void cancelStart() {
      held = null;
    }

    synchronized void endByHand() {
      endedByHand = true;
    }

    synchronized boolean endedByHand() {
      return endedByHand;
    }

    /** An APIkit router is about to dispatch from the event with this id. */
    synchronized void routing(String eventId) {
      router = eventId;
    }

    /** Whether a router at this event id has not dispatched yet; forgets it. */
    synchronized boolean dispatching(String eventId) {
      if (eventId == null || !eventId.equals(router)) {
        return false;
      }
      router = null;
      return true;
    }
  }

  private final int limit;
  private final List<Execution> dropped = new ArrayList<>(1);
  private boolean warned;
  /** Set by the first execution: with flows off, a hand-written point looks no further. */
  private volatile boolean used;
  private final Map<String, Execution> open = new LinkedHashMap<>(16, 0.75f, true) {
    private static final long serialVersionUID = 1L;

    @Override
    protected boolean removeEldestEntry(Map.Entry<String, Execution> eldest) {
      if (size() <= limit) {
        return false;
      }
      dropped.add(eldest.getValue());
      return true;
    }
  };

  Executions(int limit) {
    this.limit = limit;
  }

  void put(Execution execution, Warnings warnings) {
    Execution eldest = null;
    boolean first = false;
    synchronized (this) {
      used = true;
      open.put(execution.id, execution);
      if (!dropped.isEmpty()) {
        eldest = dropped.remove(0);
        first = !warned;
        warned = true;
      }
    }
    // Outside the lock: writing builds and masks an event.
    if (eldest != null) {
      eldest.writeStart();
    }
    if (first) {
      warnings.warn("tracePoint", "executions-full", "the map of traced executions is full (" + limit
          + "): the eldest is dropped, and it has no automatic end");
    }
  }

  /** The execution of this event id; null when there is none. */
  synchronized Execution get(String eventId) {
    return open.isEmpty() ? null : open.get(eventId);
  }

  /** The execution of the event or of its nearest ancestor; null when none is traced. */
  Execution find(String eventId) {
    return used ? search(eventId) : null;
  }

  private synchronized Execution search(String eventId) {
    if (open.isEmpty()) {
      return null;
    }
    for (String id = eventId; id != null; id = FlowStarts.parent(id)) {
      Execution execution = open.get(id);
      if (execution != null) {
        return execution;
      }
    }
    return null;
  }

  synchronized void remove(String eventId) {
    open.remove(eventId);
  }

  /** Writes every start still held and forgets the executions, when the application stops. */
  void drain() {
    List<Execution> all;
    synchronized (this) {
      all = new ArrayList<>(open.values());
      open.clear();
    }
    all.forEach(Execution::writeStart);
  }

  /** For tests: how many executions are traced now. */
  synchronized int size() {
    return open.size();
  }
}
