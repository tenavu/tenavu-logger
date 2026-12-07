/*
 * One execution of the log-request scope: the event before the call, the event after it and
 * the time between them. Why a class of its own: it is plain Java over the SDK's Chain, so
 * what a flow cannot set up (overlapping executions, an error without a Mule type, a map that
 * cannot be read) is tested without a runtime. A call that finishes is also recorded for the
 * summary of its execution, whether or not its event is written. What can go wrong: a failure while
 * logging or recording is
 * warned about and never reaches the call. The result goes on unchanged, and so does the error,
 * except a typed one that holds a connection failure, which goes on with the same type (passedOn).
 */
package com.tenavu.logger;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

import org.mule.runtime.api.connection.ConnectionException;
import org.mule.runtime.api.exception.MuleException;
import org.mule.runtime.api.message.ErrorType;
import org.mule.runtime.api.metadata.MediaType;
import org.mule.runtime.extension.api.runtime.operation.Result;
import org.mule.runtime.extension.api.runtime.process.CompletionCallback;
import org.mule.runtime.extension.api.runtime.route.Chain;

/** Times a chain and writes the events around it. */
final class OutboundCall {

  /** Where the events go. */
  interface Sink {
    boolean isEnabled(Severity severity);

    void write(Severity severity, LogEvent.Built event);
  }

  /** The summary of the execution that makes the call (contract section 1, "Summary"). */
  interface Calls {
    /** No summary: nothing is read for it. */
    Calls NONE = new Calls() {
      @Override
      public boolean recording() {
        return false;
      }

      @Override
      public void record(Map<String, Object> entry) {
        // Nothing records.
      }

      @Override
      public void failed(Throwable failure) {
        // Nothing records.
      }
    };

    boolean recording();

    void record(Map<String, Object> entry);

    /** The call could not be recorded: the execution has no summary. */
    void failed(Throwable failure);

    /** The summary of the execution at this event, held beside its start. */
    static Calls of(FlowStarts starts, String eventId, Warnings warnings) {
      return new Calls() {
        @Override
        public boolean recording() {
          return starts.recording(eventId);
        }

        @Override
        public void record(Map<String, Object> entry) {
          starts.call(eventId, entry, warnings);
        }

        @Override
        public void failed(Throwable failure) {
          starts.lose(eventId);
          warnings.warn("summary", "failed", "tenavu.summary is left out: a call could not be recorded ("
              + failure.getClass().getName() + ")");
        }
      };
    }
  }

  /**
   * The scope's parameters, as evaluated before the call; any of them may be null. {@code payload}
   * and {@code held} are what the message holds before the call, {@code headers} the DEBUG
   * allow-list, {@code target} the operation the scope wraps and {@code messageAttributes} the
   * message's attributes before the call.
   */
  record Parameters(String message, String eventName, String processStage, Map<String, Object> attributes,
      String peer, ContentReader.Source payload, TracePointFields.Held held, CallFields.Target target,
      List<String> headers, Object messageAttributes) {

    Parameters {
      held = held == null ? TracePointFields.Held.NONE : held;
      target = target == null ? CallFields.Target.NONE : target;
      headers = headers == null ? List.of() : headers;
    }

    /** A scope with nothing around it but the four parameters of the first version. */
    Parameters(String message, String eventName, String processStage, Map<String, Object> attributes) {
      this(message, eventName, processStage, attributes, null, null, null, null, null, null);
    }

    /** A scope without the attributes before the call. */
    Parameters(String message, String eventName, String processStage, Map<String, Object> attributes,
        String peer, ContentReader.Source payload, TracePointFields.Held held, CallFields.Target target,
        List<String> headers) {
      this(message, eventName, processStage, attributes, peer, payload, held, target, headers, null);
    }
  }

  private final LogEvent events;
  private final LogEvent.Context context;
  private final Warnings warnings;
  private final Sink sink;
  private final Severity level;
  private final Parameters parameters;
  private final CallFields callFields;
  private final Calls calls;
  private final DebugSession.Probe debug;
  /** What the extra line of client.start reads as the payload, when it is not the scope's own; null for none. */
  private final Supplier<ContentReader.Source> debugSent;
  /** The call builds what it sends: client.start says nothing of the scope's payload. */
  private boolean ownBody;

  /**
   * Whether the call sends something else than the scope's {@code payload}: the operation has a
   * parameter for what it sends, that parameter is not {@code #[payload]}, and the scope's XML does
   * not name a payload of its own. A parameter that cannot be read counts as something else: no
   * size is better than a wrong one.
   */
  static boolean buildsBody(CallFields.Target target, Map<?, ?> scopeWritten, Map<?, ?> configured) {
    if (target.connector() == null || scopeWritten.containsKey("payload")) {
      return false;
    }
    String parameter = AutomaticEvents.sent(target.connector(), target.operation());
    if (parameter == null) {
      return false;
    }
    Object value = configured.get(parameter);
    return value == null || !"#[payload]".equals(value.toString());
  }

  /** Leaves the scope's payload out of client.start and of its extra line. */
  OutboundCall ownBody(boolean builds) {
    this.ownBody = builds;
    return this;
  }

  OutboundCall(LogEvent events, LogEvent.Context context, Warnings warnings, Sink sink, Severity level,
      Parameters parameters) {
    this(events, context, warnings, sink, level, parameters, new CallFields(new ContextReader()));
  }

  OutboundCall(LogEvent events, LogEvent.Context context, Warnings warnings, Sink sink, Severity level,
      Parameters parameters, CallFields fields) {
    this(events, context, warnings, sink, level, parameters, fields, Calls.NONE);
  }

  OutboundCall(LogEvent events, LogEvent.Context context, Warnings warnings, Sink sink, Severity level,
      Parameters parameters, CallFields fields, Calls calls) {
    this(events, context, warnings, sink, level, parameters, fields, calls, DebugSession.Probe.OFF);
  }

  /** {@code debug} is what the debug session asks of this execution: its extra lines (DebugSession). */
  OutboundCall(LogEvent events, LogEvent.Context context, Warnings warnings, Sink sink, Severity level,
      Parameters parameters, CallFields fields, Calls calls, DebugSession.Probe debug) {
    this(events, context, warnings, sink, level, parameters, fields, calls, debug, null);
  }

  /**
   * {@code debugSent} is read only inside the extra line of client.start, after the gate and the cap
   * passed: the payload of an automatic call, which the original never reads.
   */
  OutboundCall(LogEvent events, LogEvent.Context context, Warnings warnings, Sink sink, Severity level,
      Parameters parameters, CallFields fields, Calls calls, DebugSession.Probe debug,
      Supplier<ContentReader.Source> debugSent) {
    this.debugSent = debugSent;
    this.debug = debug;
    this.calls = calls;
    this.callFields = fields;
    this.events = events;
    this.context = context;
    this.warnings = warnings;
    this.sink = sink;
    this.level = level;
    this.parameters = new Parameters(parameters.message(), parameters.eventName(), parameters.processStage(),
        copy(parameters.attributes(), warnings), parameters.peer(), parameters.payload(), parameters.held(),
        parameters.target(), parameters.headers(), parameters.messageAttributes());
  }

  /** Runs the processors of the call between the two events, or around one producer.send. */
  @SuppressWarnings("rawtypes")
  void run(Chain chain, CompletionCallback<Object, Object> callback) {
    started();
    // Started after the first event, so its logging is not counted.
    long start = System.nanoTime();
    chain.process(
        result -> {
          succeeded(result, parameters.payload() == null ? null : parameters.payload().value(), null, start);
          callback.success(result);
        },
        (error, previous) -> {
          failed(error, start);
          callback.error(passedOn(error));
        });
  }

  /** client.start, before the call; a publish writes nothing until it ends. */
  void started() {
    if (!parameters.target().publish()) {
      TracePointFields.Derived[] start = new TracePointFields.Derived[1];
      Supplier<TracePointFields.Derived> derived = () -> {
        if (start[0] == null) {
          start[0] = callFields.start(parameters.target(), parameters.peer(),
              ownBody ? TracePointFields.Held.NONE : parameters.held());
        }
        return start[0];
      };
      write(level, TracePoints.CLIENT_START, "Request started", null, null, derived, severity -> derived.get(),
          ownBody ? null : parameters::payload,
          ownBody ? null : debugSent != null ? debugSent : parameters::payload);
    }
  }

  /**
   * The event after a call that succeeded; {@code start} is the System.nanoTime before it.
   * {@code payloadBefore} is the message's payload before the call, to tell whether the result is
   * the call's own, and {@code status} the HTTP status the connector notified, or null.
   */
  void succeeded(Result<?, ?> result, Object payloadBefore, Integer status, long start) {
    succeeded(result, payloadBefore, status, since(start), true);
  }

  /**
   * For an HTTP call whose status the connector has not notified yet: records it in the summary now,
   * as the call ended and without a status, so that the end of the execution finds it whatever
   * happens to the event; returns the duration to give {@link #succeededLater}.
   */
  Long recorded(Result<?, ?> result, Object payloadBefore, long start) {
    Long duration = since(start);
    try {
      if (calls.recording()) {
        calls.record(Summary.entry(end(result, payloadBefore, null).apply(Severity.INFO).fields(), duration, null));
      }
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      calls.failed(e);
    }
    return duration;
  }

  /** The event of a call {@link #recorded} already put in the summary, with the status that arrived (or null). */
  void succeededLater(Result<?, ?> result, Object payloadBefore, Integer status, Long duration) {
    succeeded(result, payloadBefore, status, duration, false);
  }

  private Function<Severity, TracePointFields.Derived> end(Result<?, ?> result, Object payloadBefore,
      Integer status) {
    return read -> CallFields.notified(callFields.end(parameters.target(), parameters.peer(), result, read,
        parameters.headers(), warnings, parameters.messageAttributes(), payloadBefore), status);
  }

  private void succeeded(Result<?, ?> result, Object payloadBefore, Integer status, Long duration,
      boolean record) {
    CallFields.Target target = parameters.target();
    if (target.publish()) {
      finished(level, TracePoints.PRODUCER_SEND, "Message sent", duration, null,
          read -> callFields.end(target, parameters.peer(), null, read, parameters.headers(), warnings, null), null,
          null, record);
    } else {
      finished(level, TracePoints.CLIENT_END, "Request finished", duration, null,
          end(result, payloadBefore, status),
          () -> body(result),
          // The payload the call left as it was (a target) is not the response: the extra line has none.
          () -> payloadBefore != null && result.getOutput() == payloadBefore ? null : body(result), record);
    }
  }

  /** The event after a call that failed. */
  void failed(Throwable error, long start) {
    CallFields.Target target = parameters.target();
    boolean publish = target.publish();
    // ERROR whatever the level: a failed call is not hidden by a quiet level.
    finished(Severity.ERROR, publish ? TracePoints.PRODUCER_SEND : TracePoints.CLIENT_END,
        publish ? "Message not sent" : "Request failed", since(start), errorType(error),
        read -> callFields.failed(target, parameters.peer(), publish ? null : error, read, parameters.headers(),
            warnings), null);
  }

  /**
   * Records the call that finished in the summary, then writes its event. {@code derived} reads the
   * call's fields at the severity given: that of the event when it is written, INFO when only the
   * summary reads them, which then reads no DEBUG extra. Read once for both.
   */
  private void finished(Severity severity, String tracePoint, String defaultMessage, Long durationMs,
      String errorType, Function<Severity, TracePointFields.Derived> derived,
      Supplier<ContentReader.Source> payload) {
    finished(severity, tracePoint, defaultMessage, durationMs, errorType, derived, payload, payload);
  }

  /** As above, with the payload the extra line of a debug session reads when it is not the event's. */
  private void finished(Severity severity, String tracePoint, String defaultMessage, Long durationMs,
      String errorType, Function<Severity, TracePointFields.Derived> derived,
      Supplier<ContentReader.Source> payload, Supplier<ContentReader.Source> debugPayload) {
    finished(severity, tracePoint, defaultMessage, durationMs, errorType, derived, payload, debugPayload, true);
  }

  /** As above; {@code record} false when the summary already has the call. */
  private void finished(Severity severity, String tracePoint, String defaultMessage, Long durationMs,
      String errorType, Function<Severity, TracePointFields.Derived> derived,
      Supplier<ContentReader.Source> payload, Supplier<ContentReader.Source> debugPayload, boolean record) {
    TracePointFields.Derived[] once = new TracePointFields.Derived[1];
    Supplier<TracePointFields.Derived> fields = () -> {
      if (once[0] == null) {
        once[0] = derived.apply(isWritten(severity) ? severity : Severity.INFO);
      }
      return once[0];
    };
    try {
      if (record && calls.recording()) {
        calls.record(Summary.entry(fields.get().fields(), durationMs, errorType));
      }
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      calls.failed(e);
    }
    write(severity, tracePoint, defaultMessage, durationMs, errorType, fields, derived, payload, debugPayload);
  }

  private boolean isWritten(Severity severity) {
    try {
      return sink.isEnabled(severity);
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      return false;
    }
  }

  /** How deep the causes of an error are looked at; a chain longer than this is passed on as it is. */
  static final int CAUSE_LIMIT = 64;

  /**
   * The error the flow gets, with the type the call raised (SW-336). Mule (CE 4.9.0) looks for a
   * {@link ConnectionException} in the causes of what a scope raises, puts it in place of the error
   * and resolves the type again as raised by the scope: the deepest connection exception, which has
   * no type of its own, becomes TENAVU-LOGGER:CONNECTIVITY, and an on-error that matches
   * FILE:CONNECTIVITY or JMS:CONNECTIVITY no longer handles it. When the error has a Mule type and
   * its causes hold a connection exception, one connection exception with that type goes on
   * instead, with the message, cause, information and suppressed exceptions of the deepest one, so
   * no untyped one is left. The runtime would have dropped the original error anyway: the
   * description (the deepest connection's message) and the failing component (the scope) are what
   * the flow got before; only the type changes. Any other error goes on unchanged.
   */
  static Throwable passedOn(Throwable error) {
    try {
      if (!(error instanceof MuleException failure)) {
        return error;
      }
      ErrorType type = failure.getExceptionInfo().getErrorType();
      if (type == null) {
        return error;
      }
      ConnectionException deepest = null;
      Throwable current = error;
      for (int depth = 0; current != null && depth < CAUSE_LIMIT; depth++) {
        if (current instanceof ConnectionException connection) {
          deepest = connection;
        }
        Throwable cause = current.getCause();
        current = cause == current ? null : cause;
      }
      if (deepest == null || current != null) {
        return error;
      }
      ConnectionException typed = new ConnectionException(deepest.getMessage(), deepest.getCause(), type,
          deepest.getConnection().orElse(null));
      // getInfo() is a copy: each entry is added through addInfo.
      deepest.getInfo().forEach(typed::addInfo);
      for (Throwable suppressed : deepest.getSuppressed()) {
        typed.addSuppressed(suppressed);
      }
      typed.setStackTrace(deepest.getStackTrace());
      return typed;
    } catch (RuntimeException e) {
      // The error is never lost to the logging: it goes on as the call raised it.
      return error;
    }
  }

  /** The result's payload as a source, with the media type the runtime holds; no reading. */
  private static ContentReader.Source body(Result<?, ?> result) {
    MediaType type = result.getMediaType().orElse(MediaType.ANY);
    return new ContentReader.Source(result.getOutput(), type.getPrimaryType() + "/" + type.getSubType(),
        type.getCharset().orElse(StandardCharsets.UTF_8));
  }

  private static long since(long start) {
    return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
  }

  /**
   * Writes one event, and the extra line of a debug session. Everything the event reads comes
   * through the suppliers, which run only when the level is enabled and, for the payload, when the
   * level is DEBUG or TRACE; {@code forDebug} reads the fields at DEBUG, for the extra line alone.
   */
  private void write(Severity severity, String tracePoint, String defaultMessage, Long durationMs,
      String errorType, Supplier<TracePointFields.Derived> derived,
      Function<Severity, TracePointFields.Derived> forDebug, Supplier<ContentReader.Source> payload,
      Supplier<ContentReader.Source> debugPayload) {
    boolean written = false;
    boolean debugging = false;
    Instant now = null;
    try {
      // Checked first: a disabled level costs no masking.
      written = sink.isEnabled(severity);
      debugging = debug.on();
      if (written || debugging) {
        now = Instant.now();
      }
      if (written) {
        // The payload is not even looked at unless the event can carry it.
        ContentReader.Source body = payload != null && severity.isDiagnostic() && context.payloadEnabled()
            ? payload.get()
            : null;
        LogEvent.Fields fields = new LogEvent.Fields(message(defaultMessage), parameters.eventName(), tracePoint,
            parameters.processStage(), null, null, body, parameters.attributes(),
            new LogEvent.Call(durationMs, errorType), derived.get());
        sink.write(severity, events.build(context, severity, fields, now));
      }
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      // A class that fails to load in an appender must not leave the callback uncalled.
      warnings.warn("event", "failed", "an event of the scope could not be written (" + e.getClass().getName() + ")");
    }
    if (debugging) {
      extra(written, severity, tracePoint, defaultMessage, durationMs, errorType, forDebug, debugPayload, now);
    }
  }

  private String message(String defaultMessage) {
    return parameters.message() == null || parameters.message().isEmpty() ? defaultMessage : parameters.message();
  }

  /**
   * The extra line of a debug session for the event just written, or that would have been: not for
   * an event written at DEBUG or TRACE, and none for a producer.send. It takes, records and releases
   * nothing. Its payload only when the call's connector is known and is not db, and the call did not
   * fail (contract section 1, "DEBUG").
   */
  private void extra(boolean written, Severity severity, String tracePoint, String defaultMessage, Long durationMs,
      String errorType, Function<Severity, TracePointFields.Derived> forDebug,
      Supplier<ContentReader.Source> payload, Instant now) {
    try {
      if (!DebugSession.line(severity, written, true) || TracePoints.PRODUCER_SEND.equals(tracePoint)) {
        return;
      }
      DebugSession.Ticket ticket = debug.ask();
      if (ticket == null) {
        return;
      }
      TracePointFields.Derived derived = forDebug.apply(Severity.DEBUG);
      boolean allowed = payload != null && errorType == null && context.payloadEnabled()
          && derived.fields().get("tenavu.connector") instanceof String connector && !connector.equals("db");
      LogEvent.Fields fields = new LogEvent.Fields(message(defaultMessage), parameters.eventName(), tracePoint,
          parameters.processStage(), null, null, allowed ? payload.get() : null, parameters.attributes(),
          new LogEvent.Call(durationMs, errorType), derived);
      LogEvent.Built line = events.extra(context, severity, fields, now);
      if (line != null) {
        debug.write(ticket, line, warnings);
      }
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      // The class only: the original is written and the flow goes on.
      warnings.warn("debug", "failed",
          "an extra line of the debug session could not be written (" + e.getClass().getName() + ")");
    }
  }

  /** The Mule error type, from the public interface of what the chain raises; null when none. */
  private static String errorType(Throwable error) {
    try {
      if (error instanceof MuleException failure) {
        ErrorType type = failure.getExceptionInfo().getErrorType();
        if (type != null) {
          return type.getNamespace() + ":" + type.getIdentifier();
        }
      }
    } catch (RuntimeException e) {
      // The event is written without a type; the error itself goes on.
    }
    return null;
  }

  /** The call may change the map after it was evaluated; the events must not see that. */
  private static Map<String, Object> copy(Map<String, Object> attributes, Warnings warnings) {
    if (attributes == null) {
      return null;
    }
    try {
      return new LinkedHashMap<>(attributes);
    } catch (RuntimeException e) {
      warnings.warn("attributes", "unreadable",
          "attributes could not be read (" + e.getClass().getName() + "): they are left out");
      return null;
    }
  }
}
