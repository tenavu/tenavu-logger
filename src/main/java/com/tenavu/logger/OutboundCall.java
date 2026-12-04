/*
 * One execution of the log-request scope: the event before the call, the event after it and
 * the time between them. Why a class of its own: it is plain Java over the SDK's Chain, so
 * what a flow cannot set up (overlapping executions, an error without a Mule type, a map that
 * cannot be read) is tested without a runtime. What can go wrong: a failure while logging is
 * warned about and never reaches the call, whose result or error goes on unchanged.
 */
package com.tenavu.logger;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.mule.runtime.api.exception.MuleException;
import org.mule.runtime.api.message.ErrorType;
import org.mule.runtime.extension.api.runtime.process.CompletionCallback;
import org.mule.runtime.extension.api.runtime.route.Chain;

/** Times a chain and writes the events around it. */
final class OutboundCall {

  /** Where the events go. */
  interface Sink {
    boolean isEnabled(Severity severity);

    void write(Severity severity, LogEvent.Built event);
  }

  /** The scope's parameters, as evaluated before the call; any of them may be null. */
  record Parameters(String message, String eventName, String processStage, Map<String, Object> attributes) {
  }

  private static final String BEFORE = TracePoints.CLIENT_START;
  private static final String AFTER = TracePoints.CLIENT_END;

  private final LogEvent events;
  private final LogEvent.Context context;
  private final Warnings warnings;
  private final Sink sink;
  private final Severity level;
  private final Parameters parameters;

  OutboundCall(LogEvent events, LogEvent.Context context, Warnings warnings, Sink sink, Severity level,
      Parameters parameters) {
    this.events = events;
    this.context = context;
    this.warnings = warnings;
    this.sink = sink;
    this.level = level;
    this.parameters = new Parameters(parameters.message(), parameters.eventName(), parameters.processStage(),
        copy(parameters.attributes(), warnings));
  }

  /** Runs the processors of the call between the two events. */
  void run(Chain chain, CompletionCallback<Object, Object> callback) {
    write(level, BEFORE, "Request started", null, null);
    // Started after the first event, so its logging is not counted.
    long start = System.nanoTime();
    chain.process(
        result -> {
          write(level, AFTER, "Request finished", since(start), null);
          callback.success(result);
        },
        (error, previous) -> {
          // ERROR whatever the level: a failed call is not hidden by a quiet level.
          write(Severity.ERROR, AFTER, "Request failed", since(start), errorType(error));
          callback.error(error);
        });
  }

  private static long since(long start) {
    return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
  }

  private void write(Severity severity, String tracePoint, String defaultMessage, Long durationMs, String errorType) {
    try {
      // Checked first: a disabled level costs no masking.
      if (!sink.isEnabled(severity)) {
        return;
      }
      String message = parameters.message() == null || parameters.message().isEmpty()
          ? defaultMessage
          : parameters.message();
      LogEvent.Fields fields = new LogEvent.Fields(message, parameters.eventName(), tracePoint,
          parameters.processStage(), null, null, null, parameters.attributes(),
          new LogEvent.Call(durationMs, errorType));
      sink.write(severity, events.build(context, severity, fields, Instant.now()));
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      // A class that fails to load in an appender must not leave the callback uncalled.
      warnings.warn("event", "failed", "an event of the scope could not be written (" + e.getClass().getName() + ")");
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
