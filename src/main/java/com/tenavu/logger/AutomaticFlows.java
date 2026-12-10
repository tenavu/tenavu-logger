/*
 * The automatic start and end of the executions flow sources start (contract section 1,
 * "Automatic events"), from Mule's pipeline notifications. Why plain Java over the Event the
 * runtime notifies: the rules are tested without a runtime. The start is held while the execution
 * may still log its own, and then written with the time and the fields of its beginning. The end
 * carries the summary of the execution, with the error that left the flow. What can
 * go wrong: nothing is thrown; what cannot be read or written is left out, with a warning.
 */
package com.tenavu.logger;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

import org.mule.runtime.api.component.ComponentIdentifier;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.event.Event;
import org.mule.runtime.api.metadata.TypedValue;
import org.slf4j.Logger;

/** Writes the flow events. */
final class AutomaticFlows {

  static final String STARTED = "Flow started";
  static final String FINISHED = "Flow finished";
  static final String FAILED = "Flow failed";

  private final Shared.Loaded loaded;
  private final Set<String> exclude;
  /** Read at the first execution: sub-flows are not all there when the application deploys. */
  private final Supplier<FlowModel> reader;
  private final Executions executions;
  private final FlowStarts starts;
  private final BusinessKeys keys;
  private final Categories categories;
  /** The location of a failing component, for the summary's error. */
  private final Function<String, TracePointFields.Place> places;
  private final ContextReader contextReader = new ContextReader();
  private final TracePointFields context = new TracePointFields(contextReader);
  private final DebugSession debug;
  private final Set<String> warned = ConcurrentHashMap.newKeySet();
  private volatile FlowModel model;

  AutomaticFlows(Shared.Loaded loaded, Set<String> exclude, Supplier<FlowModel> reader, Executions executions,
      FlowStarts starts, BusinessKeys keys, Categories categories, Function<String, TracePointFields.Place> places) {
    this(loaded, exclude, reader, executions, starts, keys, categories, places, DebugSession.NONE);
  }

  /** {@code debug} is the application's debug session: its extra lines for the executions it matches. */
  AutomaticFlows(Shared.Loaded loaded, Set<String> exclude, Supplier<FlowModel> reader, Executions executions,
      FlowStarts starts, BusinessKeys keys, Categories categories, Function<String, TracePointFields.Place> places,
      DebugSession debug) {
    this.debug = debug;
    this.places = places;
    this.loaded = loaded;
    this.exclude = exclude;
    this.reader = reader;
    this.executions = executions;
    this.starts = starts;
    this.keys = keys;
    this.categories = categories;
  }

  /** PROCESS_START of {@code flow}. */
  void started(String flow, Event event) {
    try {
      // Unusable settings are warned about once (Shared); nothing is written and nothing else is said.
      if (!loaded.usable()) {
        return;
      }
      String id = event.getContext().getId();
      Executions.Execution open = executions.find(id);
      if (open != null) {
        // A flow reached by reference; the one an APIkit router dispatches to decides the held start.
        if (open.dispatching(FlowStarts.parent(id)) && !open.canLogStart && !model().canLogStart(flow)
            && !model().routes(flow)) {
          open.writeStart();
        }
        return;
      }
      // The source of the flow itself: a flow reached by reference keeps its caller's location.
      ComponentLocation origin = event.getContext().getOriginatingLocation();
      if (origin == null || !(flow + "/source").equals(origin.getLocation()) || exclude.contains(flow)) {
        return;
      }
      open(id, flow, origin.getComponentIdentifier().getIdentifier(), event);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      failed("start", flow, e);
    }
  }

  private void open(String id, String flow, ComponentIdentifier source, Event event) {
    Warnings warnings = Shared.warnings(warned, flow);
    Instant now = Instant.now();
    boolean canLogStart = model().canLogStart(flow);
    boolean hold = canLogStart || model().routes(flow);
    // Before anything that can fail: the end needs the execution whatever becomes of its start.
    starts.start(id, warnings);
    Runnable start = null;
    try {
      start = start(id, flow, source, event, now, warnings);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      failed("start", flow, e);
    }
    Executions.Execution execution = new Executions.Execution(id, flow, canLogStart, start);
    executions.put(execution, warnings);
    if (!hold) {
      execution.writeStart();
    }
  }

  /** Takes the business key and the fields of the beginning; returns what writes them. */
  private Runnable start(String id, String flow, ComponentIdentifier source, Event event, Instant now,
      Warnings warnings) {
    String point = AutomaticEvents.start(source.getNamespace(), source.getName());
    TypedValue<Object> attributes = event.getMessage().getAttributes();
    Object messageAttributes = attributes == null ? null : attributes.getValue();
    // Also when the logger is off: later events need the key.
    TracePointFields.Trail trail = context.trail(id, point, null, messageAttributes,
        loaded.settings().adopt(), keys, loaded.policy(), warnings);
    // Before the level check, like the key: the client is read whether or not the start is written.
    Extra extra = extraOfStart(id, point, source, event, messageAttributes, trail, now, flow, warnings);
    Logger logger = categories.operation(point, null, warnings);
    Runnable original = null;
    if (Severity.INFO.isEnabled(logger)) {
      TracePointFields.Derived derived = context.derive(new TracePointFields.Inputs(point, Severity.INFO,
          messageAttributes, LogOperations.held(event.getMessage().getPayload()), null, null, null,
          Triggers.of(source.getNamespace(), source.getName()), List.of(), null), warnings);
      LogEvent.Context of = loaded.context(event.getCorrelationId(), flow, trail);
      original = () -> write(logger, Severity.INFO, of, STARTED, point, derived, null, now, flow);
    }
    if (extra == null) {
      return original;
    }
    // Held with the start: written when it is, and dropped when a hand-written start replaces it.
    Runnable first = original;
    return () -> {
      if (first != null) {
        first.run();
      }
      debug.emitHeld(extra.match(), extra.line(), warnings);
    };
  }

  /** The extra line of a matched start, built when the start is handled, and the match that asks it again. */
  private record Extra(DebugSession.Match match, LogEvent.Built line) {
  }

  /**
   * The debug session at a start: reads the client id (the mark holds from this event on, written
   * or not, held or not), matches, and builds the extra line with what DEBUG adds, the payload
   * included, before the flow reads the inbound stream. Null when nothing is to be written.
   */
  private Extra extraOfStart(String id, String point, ComponentIdentifier source, Event event,
      Object messageAttributes, TracePointFields.Trail trail, Instant now, String flow, Warnings warnings) {
    if (!debug.open()) {
      return null;
    }
    try {
      if (TracePoints.SERVER_START.equals(point)) {
        debug.markClient(id, messageAttributes, contextReader, keys, warnings);
      }
      DebugSession.Match match = debug.match(event.getCorrelationId(), trail.businessKey(), keys, id);
      if (match == null || debug.ask(match) == null) {
        return null;
      }
      TracePointFields.Derived derived = context.derive(new TracePointFields.Inputs(point, Severity.DEBUG,
          messageAttributes, LogOperations.held(event.getMessage().getPayload()), null, null, null,
          Triggers.of(source.getNamespace(), source.getName()), loaded.settings().headers(), null), warnings);
      LogEvent.Fields fields = new LogEvent.Fields(STARTED, null, point, null, null, null,
          LogOperations.source(event.getMessage().getPayload()), null, null, derived, null);
      LogEvent.Built line = new LogEvent(loaded.policy(), warnings)
          .extra(loaded.context(event.getCorrelationId(), flow, trail), Severity.INFO, fields, now);
      return line == null ? null : new Extra(match, line);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      warnings.warn("debug", "start", "the extra line of the automatic start could not be built ("
          + e.getClass().getName() + ")");
      return null;
    }
  }

  /** PROCESS_END, or PROCESS_COMPLETE with an exception: {@code error} is whether one left the flow. */
  void ended(String flow, Event event, boolean error) {
    try {
      String id = event.getContext().getId();
      Executions.Execution execution = executions.get(id);
      // A failed flow reached by flow-ref completes with its caller's event id (CE 4.9.0).
      if (execution == null || !execution.flow.equals(flow)) {
        return;
      }
      executions.remove(id);
      execution.writeStart();
      end(execution, event, error);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      failed("end", flow, e);
    }
  }

  private void end(Executions.Execution execution, Event event, boolean error) {
    String id = execution.id;
    String flow = execution.flow;
    Warnings warnings = Shared.warnings(warned, flow);
    // Taken first, so that both are released whatever follows.
    FlowStarts.Ended ended = starts.take(id);
    ComponentLocation origin = event.getContext().getOriginatingLocation();
    ComponentIdentifier source = origin.getComponentIdentifier().getIdentifier();
    String point = AutomaticEvents.end(source.getNamespace(), source.getName());
    TracePointFields.Trail trail = context.trail(id, point, null, null, false, keys, loaded.policy(), warnings);
    if (execution.endedByHand()) {
      return;
    }
    Severity severity = error ? Severity.ERROR : Severity.INFO;
    Logger logger = categories.operation(point, null, warnings);
    boolean debugging = debug.open();
    boolean written = severity.isEnabled(logger);
    Instant now = written || debugging ? Instant.now() : null;
    if (written) {
      TracePointFields.Derived derived = derivedEnd(point, severity, event, error, ended, List.of(), warnings);
      write(logger, severity, loaded.context(event.getCorrelationId(), flow, trail), error ? FAILED : FINISHED,
          point, derived, summary(ended, event, error, warnings), now, flow);
    }
    if (debugging) {
      extraOfEnd(execution, event, error, severity, point, trail, ended, now, warnings);
    }
  }

  /**
   * The fields of an automatic end, from the variables: httpStatus, or tenavuErrorStatus when an
   * error left the flow, and, when none did, tenavuOutcome (only partial is read) with
   * tenavuFailedStatuses.
   */
  private TracePointFields.Derived derivedEnd(String point, Severity severity, Event event, boolean error,
      FlowStarts.Ended ended, List<String> headers, Warnings warnings) {
    String outcome = null;
    Object failed = null;
    TypedValue<?> given = error ? null : event.getVariables().get("tenavuOutcome");
    if (given != null && given.getValue() != null) {
      if (given.getValue() instanceof CharSequence text && TracePointFields.PARTIAL.equals(text.toString())) {
        outcome = TracePointFields.PARTIAL;
        @SuppressWarnings("unchecked")
        TypedValue<Object> statuses = (TypedValue<Object>) event.getVariables().get("tenavuFailedStatuses");
        failed = LogOperations.statuses(LogOperations.source(statuses));
      } else {
        warnings.warn("tenavuOutcome", "value", "vars.tenavuOutcome is ignored: only partial is read");
      }
    }
    TypedValue<?> status = event.getVariables().get("httpStatus");
    // The error connector leaves what the listener answers here; httpStatus may still hold the
    // success status the flow set before it failed.
    TypedValue<?> handled = error ? event.getVariables().get("tenavuErrorStatus") : null;
    if (handled != null && handled.getValue() != null) {
      if (TracePointFields.usable(handled.getValue()) != null) {
        status = handled;
      } else {
        warnings.warn("tenavuErrorStatus", "value",
            "vars.tenavuErrorStatus is ignored: not a whole number from 100 to 599");
      }
    }
    return context.derive(new TracePointFields.Inputs(point, severity, null,
        LogOperations.held(event.getMessage().getPayload()), error ? Boolean.TRUE : null,
        status == null ? null : status.getValue(), ended.durationMs(), null, headers, null, null, outcome, failed,
        null), warnings);
  }

  /** The extra line of a matched end: its payload, with the duration of the original and no summary. */
  private void extraOfEnd(Executions.Execution execution, Event event, boolean error, Severity severity,
      String point, TracePointFields.Trail trail, FlowStarts.Ended ended, Instant now, Warnings warnings) {
    try {
      DebugSession.Match match = debug.match(event.getCorrelationId(), trail.businessKey(), keys, execution.id);
      DebugSession.Ticket ticket = match == null ? null : debug.ask(match);
      if (ticket == null) {
        return;
      }
      TracePointFields.Derived derived = derivedEnd(point, Severity.DEBUG, event, error, ended,
          loaded.settings().headers(), warnings);
      LogEvent.Fields fields = new LogEvent.Fields(error ? FAILED : FINISHED, null, point, null, null, null,
          LogOperations.source(event.getMessage().getPayload()), null, null, derived, null);
      LogEvent.Built line = new LogEvent(loaded.policy(), warnings)
          .extra(loaded.context(event.getCorrelationId(), execution.flow, trail), severity, fields, now);
      if (line != null) {
        debug.emit(ticket, line, warnings);
      }
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      warnings.warn("debug", "end", "the extra line of the automatic end could not be written ("
          + e.getClass().getName() + ")");
    }
  }

  /** The summary the end carries, with the error that left the flow; null when it carries none. */
  private Map<String, Object> summary(FlowStarts.Ended ended, Event event, boolean error, Warnings warnings) {
    if (!ended.carries() || !loaded.settings().summary()) {
      return null;
    }
    try {
      return Summary.of(ended.summary(), error ? event.getError().orElse(null) : null, places);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      warnings.warn("summary", "failed", "tenavu.summary is left out: it could not be built ("
          + e.getClass().getName() + ")");
      return null;
    }
  }

  /** An APIkit router is about to run at this event. */
  void routing(String eventId) {
    Executions.Execution execution = executions.find(eventId);
    if (execution != null) {
      execution.routing(eventId);
    }
  }

  /** The router at this event returned: one that dispatched nowhere leaves no hand-written start to wait for. */
  void routed(String eventId) {
    Executions.Execution execution = executions.find(eventId);
    if (execution != null && execution.dispatching(eventId) && !execution.canLogStart) {
      execution.writeStart();
    }
  }

  private FlowModel model() {
    FlowModel read = model;
    if (read == null) {
      synchronized (this) {
        read = model;
        if (read == null) {
          try {
            read = reader.get();
          } catch (RuntimeException | LinkageError e) {
            Shared.warnings(warned, "model").warn("tracePoint", "model", "the configuration could not be read ("
                + e.getClass().getName() + "): every automatic start is written at the end of its execution");
            read = FlowModel.UNKNOWN;
          }
          model = read;
        }
      }
    }
    return read;
  }

  private void write(Logger logger, Severity severity, LogEvent.Context of, String body, String point,
      TracePointFields.Derived derived, Map<String, Object> summary, Instant at, String flow) {
    Warnings warnings = Shared.warnings(warned, flow);
    try {
      LogEvent.Fields fields =
          new LogEvent.Fields(body, null, point, null, null, null, null, null, null, derived, summary);
      EventWriter.write(logger, severity,
          new LogEvent(loaded.policy(), warnings).build(of, severity, fields, at), warnings);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      failed("event", flow, e);
    }
  }

  private void failed(String what, String flow, Throwable e) {
    // The class only: the message can quote the data.
    Shared.warnings(warned, flow).warn("automatic", what, "the automatic " + what + " of the flow " + flow
        + " could not be written (" + e.getClass().getName() + ")");
  }
}
