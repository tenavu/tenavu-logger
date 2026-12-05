/*
 * One execution of the log-request scope: the event before the call, the event after it and
 * the time between them. Why a class of its own: it is plain Java over the SDK's Chain, so
 * what a flow cannot set up (overlapping executions, an error without a Mule type, a map that
 * cannot be read) is tested without a runtime. What can go wrong: a failure while logging is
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

  OutboundCall(LogEvent events, LogEvent.Context context, Warnings warnings, Sink sink, Severity level,
      Parameters parameters) {
    this(events, context, warnings, sink, level, parameters, new CallFields(new ContextReader()));
  }

  OutboundCall(LogEvent events, LogEvent.Context context, Warnings warnings, Sink sink, Severity level,
      Parameters parameters, CallFields fields) {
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
      write(level, TracePoints.CLIENT_START, "Request started", null, null,
          () -> callFields.start(parameters.target(), parameters.peer(), parameters.held()), parameters::payload);
    }
  }

  /**
   * The event after a call that succeeded; {@code start} is the System.nanoTime before it.
   * {@code payloadBefore} is the message's payload before the call, to tell whether the result is
   * the call's own, and {@code status} the HTTP status the connector notified, or null.
   */
  void succeeded(Result<?, ?> result, Object payloadBefore, Integer status, long start) {
    CallFields.Target target = parameters.target();
    if (target.publish()) {
      write(level, TracePoints.PRODUCER_SEND, "Message sent", since(start), null,
          () -> callFields.end(target, parameters.peer(), null, level, parameters.headers(), warnings, null), null);
    } else {
      write(level, TracePoints.CLIENT_END, "Request finished", since(start), null,
          () -> CallFields.notified(callFields.end(target, parameters.peer(), result, level, parameters.headers(),
              warnings, parameters.messageAttributes(), payloadBefore), status),
          () -> body(result));
    }
  }

  /** The event after a call that failed. */
  void failed(Throwable error, long start) {
    CallFields.Target target = parameters.target();
    boolean publish = target.publish();
    // ERROR whatever the level: a failed call is not hidden by a quiet level.
    write(Severity.ERROR, publish ? TracePoints.PRODUCER_SEND : TracePoints.CLIENT_END,
        publish ? "Message not sent" : "Request failed", since(start), errorType(error),
        () -> callFields.failed(target, parameters.peer(), publish ? null : error, warnings), null);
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
   * Writes one event. Everything the event reads comes through the suppliers, which run only
   * when the level is enabled and, for the payload, when the level is DEBUG or TRACE.
   */
  private void write(Severity severity, String tracePoint, String defaultMessage, Long durationMs,
      String errorType, Supplier<TracePointFields.Derived> derived, Supplier<ContentReader.Source> payload) {
    try {
      // Checked first: a disabled level costs no masking.
      if (!sink.isEnabled(severity)) {
        return;
      }
      String message = parameters.message() == null || parameters.message().isEmpty()
          ? defaultMessage
          : parameters.message();
      // The payload is not even looked at unless the event can carry it.
      ContentReader.Source body = payload != null && severity.isDiagnostic() && context.payloadEnabled()
          ? payload.get()
          : null;
      LogEvent.Fields fields = new LogEvent.Fields(message, parameters.eventName(), tracePoint,
          parameters.processStage(), null, null, body, parameters.attributes(),
          new LogEvent.Call(durationMs, errorType), derived.get());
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
