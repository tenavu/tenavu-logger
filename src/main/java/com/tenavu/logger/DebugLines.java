/*
 * What the hand-written operations ask of the debug session: the client mark at a server.start and
 * the extra line of an event (contract section 1, "Debug session"). Why a class of its own: the
 * operations class holds the session as a static, and this takes it as an argument, so that the
 * gate, the cap and the lookups are tested without a runtime. Each method asks the gate itself, so
 * nothing is read, matched or counted when the session is off or its category is below DEBUG. What
 * can go wrong: nothing is thrown; a failure leaves the line out with a warning that names the class.
 */
package com.tenavu.logger;

import java.time.Instant;
import java.util.function.Function;
import java.util.function.Supplier;

final class DebugLines {

  private final DebugSession session;
  private final BusinessKeys keys;
  private final ContextReader reader;

  DebugLines(DebugSession session, BusinessKeys keys, ContextReader reader) {
    this.session = session;
    this.keys = keys;
    this.reader = reader;
  }

  /** Marks the execution with the client id of its start, when it is one the session holds. */
  void markClient(String tracePoint, String execution, Object messageAttributes, Warnings warnings) {
    if (!TracePoints.SERVER_START.equals(tracePoint) || !session.open()) {
      return;
    }
    try {
      session.markClient(execution, messageAttributes, reader, keys, warnings);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      warnings.warn("debug", "mark", "the client of the debug session could not be read ("
          + e.getClass().getName() + ")");
    }
  }

  /**
   * The extra line for an event, written whether or not the event is, and not for one written at
   * DEBUG or TRACE. {@code known} is the trail the event carries, null to look it up; the lookup
   * runs only when the session holds business keys, or once the event has matched (by its correlation
   * id or its client mark) and the line needs the key. {@code fields} reads the event for severity DEBUG. It takes,
   * records and releases nothing.
   */
  void line(String correlationId, String eventId, Severity severity, boolean written, Instant now,
      TracePointFields.Trail known, Supplier<TracePointFields.Trail> lookup,
      Function<TracePointFields.Trail, LogEvent.Context> context, Supplier<LogEvent.Fields> fields, LogEvent events,
      Warnings warnings) {
    try {
      if (!session.open() || !DebugSession.line(severity, written, true)) {
        return;
      }
      TracePointFields.Trail trail = known;
      DebugSession.Probe probe;
      DebugSession.Ticket ticket;
      if (session.trailNeeded()) {
        trail = trail != null ? trail : lookup.get();
        probe = session.probe(correlationId, trail.businessKey(), keys, eventId);
        ticket = probe.ask();
      } else {
        // No keys held: nothing is looked up for a request that does not match.
        probe = session.probe(correlationId, null, keys, eventId);
        ticket = probe.ask();
        if (ticket != null && trail == null) {
          trail = lookup.get();
        }
      }
      if (ticket == null) {
        return;
      }
      LogEvent.Built line = events.extra(context.apply(trail), severity, fields.get(), now);
      if (line != null) {
        probe.write(ticket, line, warnings);
      }
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      warnings.warn("debug", "failed",
          "an extra line of the debug session could not be written (" + e.getClass().getName() + ")");
    }
  }
}
