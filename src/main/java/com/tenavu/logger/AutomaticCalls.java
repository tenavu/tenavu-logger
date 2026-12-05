/*
 * The automatic events of outbound calls (contract section 1, "Automatic events", "Calls"), from a
 * processor interceptor: what log-request writes around the same call, built by OutboundCall. The
 * runtime shares one interceptor among executions, so the state of a call lives in what around
 * returns. Nothing reads the payload, changes the event or the parameters, or touches the result.
 * What can go wrong: nothing is thrown; what cannot be read or written is left out, with a
 * warning, and the call goes on as it would.
 */
package com.tenavu.logger;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

import org.mule.runtime.api.component.ComponentIdentifier;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.component.location.LocationPart;
import org.mule.runtime.api.interception.InterceptionAction;
import org.mule.runtime.api.interception.InterceptionEvent;
import org.mule.runtime.api.interception.ProcessorParameterValue;
import org.mule.runtime.api.message.Message;
import org.mule.runtime.api.meta.model.ExtensionModel;
import org.mule.runtime.api.metadata.TypedValue;
import org.mule.runtime.extension.api.runtime.operation.Result;
import org.slf4j.Logger;

/** Writes the call events. */
final class AutomaticCalls {

  /** The scopes remembered, and the targeted requests waited for. */
  static final int LIMIT = 10_000;
  private static final String TARGET = "target";
  private static final String PAYLOAD = "#[payload]";

  private final Shared.Loaded loaded;
  private final Set<String> connectors;
  private final Function<String, java.util.Optional<String>> property;
  /** Internal API, for the declared attributes type of an operation (ADR 9). */
  private final Supplier<? extends Iterable<ExtensionModel>> extensions;
  private final BusinessKeys keys;
  private final Categories categories;
  private final CallFields callFields = new CallFields(new ContextReader());
  private final Set<String> warned = ConcurrentHashMap.newKeySet();
  /** One rule per operation the configuration uses. */
  private final Map<String, AttributesRule> rules = new ConcurrentHashMap<>();
  /** The event ids the processors written inside a log-request run under. */
  private final Map<String, Boolean> scopes = bounded();
  /** The status of each targeted http:request in progress, by event id and location. */
  private final Map<String, Status> targeted = bounded();

  /** What the HTTP connector notifies of one response. */
  private static final class Status {
    private volatile Integer code;
  }

  AutomaticCalls(Shared.Loaded loaded, Set<String> connectors, Function<String, java.util.Optional<String>> property,
      Supplier<? extends Iterable<ExtensionModel>> extensions, BusinessKeys keys, Categories categories) {
    this.loaded = loaded;
    this.connectors = connectors;
    this.property = property;
    this.extensions = extensions;
    this.keys = keys;
    this.categories = categories;
  }

  private static <V> Map<String, V> bounded() {
    return new LinkedHashMap<>(16, 0.75f, true) {
      private static final long serialVersionUID = 1L;

      @Override
      protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
        return size() > LIMIT;
      }
    };
  }

  /** Whether the component is a call or publish operation of a listed connector. */
  boolean traces(ComponentLocation location) {
    ComponentIdentifier identifier = location.getComponentIdentifier().getIdentifier();
    return connectors.contains(identifier.getNamespace())
        && !AutomaticEvents.points(identifier.getNamespace(), identifier.getName()).isEmpty();
  }

  /** Whether the processor is written directly inside a log-request. */
  static boolean inScope(ComponentLocation location) {
    List<LocationPart> parts = location.getParts();
    // ... , the scope, "processors", the processor.
    return parts.size() > 2 && parts.get(parts.size() - 3).getPartIdentifier()
        .map(typed -> "tenavu-logger".equals(typed.getIdentifier().getNamespace())
            && "log-request".equals(typed.getIdentifier().getName()))
        .orElse(false);
  }

  /** A processor of a log-request runs under this event id: the scope's calls and what it references. */
  void scope(String eventId) {
    synchronized (scopes) {
      scopes.put(eventId, Boolean.TRUE);
    }
  }

  private boolean wrapped(String eventId) {
    synchronized (scopes) {
      if (scopes.isEmpty()) {
        return false;
      }
      for (String id = eventId; id != null; id = FlowStarts.parent(id)) {
        if (scopes.get(id) != null) {
          return true;
        }
      }
      return false;
    }
  }

  /** Runs the call between its events. */
  CompletableFuture<InterceptionEvent> around(ComponentLocation location,
      Map<String, ProcessorParameterValue> parameters, InterceptionEvent event, InterceptionAction action) {
    Call call = null;
    try {
      if (!wrapped(event.getContext().getId())) {
        call = new Call(location, parameters, event);
      }
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      failed(location, e);
    }
    if (call == null) {
      return action.proceed();
    }
    Call started = call;
    // The same result or error goes on: whenComplete changes neither, and nothing is thrown in it.
    return action.proceed().whenComplete(started::complete);
  }

  /** The HTTP connector's notification of a response; {@code data} has getStatusCode. */
  void response(String eventId, String location, Object data) {
    Status status;
    synchronized (targeted) {
      status = targeted.isEmpty() ? null : targeted.get(eventId + ' ' + location);
    }
    if (status != null && new ContextReader().read(data, "getStatusCode", "http.response.status_code",
        Shared.warnings(warned, location)) instanceof Integer code) {
      status.code = code;
    }
  }

  /** One execution of one operation. */
  private final class Call {
    private final ComponentLocation location;
    private final Warnings warnings;
    private final OutboundCall events;
    private final long start;
    private final Object attributesBefore;
    private final Object payloadBefore;
    private final boolean target;
    private final String waiting;

    private Call(ComponentLocation location, Map<String, ProcessorParameterValue> parameters,
        InterceptionEvent event) {
      this.location = location;
      this.warnings = Shared.warnings(warned, location.getLocation());
      ComponentIdentifier identifier = location.getComponentIdentifier().getIdentifier();
      String connector = identifier.getNamespace();
      String operation = identifier.getName();
      boolean publish = AutomaticEvents.isPublish(connector, operation);
      Message message = event.getMessage();
      this.attributesBefore = message.getAttributes() == null ? null : message.getAttributes().getValue();
      this.payloadBefore = message.getPayload() == null ? null : message.getPayload().getValue();
      this.target = provided(parameters, TARGET) != null;
      if (target && "http".equals(connector)) {
        waiting = event.getContext().getId() + ' ' + location.getLocation();
        synchronized (targeted) {
          targeted.put(waiting, new Status());
        }
      } else {
        waiting = null;
      }
      CallFields.Target called = new CallFields.Target(connector, operation,
          new TracePointFields.Place(location.getFileName().orElse(null), location.getLineInFile().orElse(null),
              location.getLocation()),
          publish, rule(connector, operation), false);
      // The size and media type of what is sent are the payload's only when it is what is sent.
      String body = provided(parameters, "body");
      TracePointFields.Held held = body == null || body.equals(PAYLOAD)
          ? LogOperations.held(message.getPayload())
          : TracePointFields.Held.NONE;
      String key = keys.find(event.getContext().getId());
      LogEvent.Context context = loaded.context(event.getCorrelationId(), location.getRootContainerName(),
          key == null ? TracePointFields.Trail.NONE : new TracePointFields.Trail(key, false));
      Logger logger = categories.call(publish, connector, null, warnings);
      this.events = new OutboundCall(new LogEvent(loaded.policy(), warnings), context, warnings,
          new OutboundCall.Sink() {
            @Override
            public boolean isEnabled(Severity severity) {
              return severity.isEnabled(logger);
            }

            @Override
            public void write(Severity severity, LogEvent.Built built) {
              EventWriter.write(logger, severity, built, warnings);
            }
          },
          Severity.INFO,
          new OutboundCall.Parameters(null, null, null, null, peer(parameters), null, held, called,
              loaded.settings().headers(), attributesBefore),
          callFields);
      events.started();
      // Started after the first event, so its logging is not counted.
      this.start = System.nanoTime();
    }

    private void complete(InterceptionEvent result, Throwable thrown) {
      try {
        Integer status = null;
        if (waiting != null) {
          Status notified;
          synchronized (targeted) {
            notified = targeted.remove(waiting);
          }
          status = notified == null ? null : notified.code;
        }
        // A failed operation can complete with neither a result nor an error (CE 4.9.0).
        if (thrown != null || result == null) {
          events.failed(thrown instanceof CompletionException && thrown.getCause() != null ? thrown.getCause()
              : thrown, start);
        } else {
          events.succeeded(result(result.getMessage()), payloadBefore, status, start);
        }
      } catch (RuntimeException | StackOverflowError | LinkageError e) {
        failed(location, e);
      }
    }

    /**
     * The message after the call, as a result: with a target it is the one from before, whose
     * attributes and payload CallFields knows to be an earlier call's. Nothing is read.
     */
    private Result<Object, Object> result(Message message) {
      Result.Builder<Object, Object> result = Result.builder();
      TypedValue<Object> payload = message.getPayload();
      if (payload != null) {
        result.output(payload.getValue());
        payload.getByteLength().ifPresent(result::length);
      }
      if (message.getAttributes() != null) {
        result.attributes(message.getAttributes().getValue());
      }
      return result.build();
    }
  }

  private AttributesRule rule(String connector, String operation) {
    return rules.computeIfAbsent(connector + ':' + operation, key -> {
      try {
        return AttributesRule.of(extensions.get(), connector, operation);
      } catch (RuntimeException | LinkageError e) {
        return AttributesRule.HTTP_ONLY;
      }
    });
  }

  /** The logical name of the configuration the call uses; null when the application gives none. */
  private String peer(Map<String, ProcessorParameterValue> parameters) {
    String config = provided(parameters, "config-ref");
    if (config == null || config.startsWith("#[")) {
      return null;
    }
    return property.apply(Automatic.PEERS + config).filter(name -> !name.isEmpty()).orElse(null);
  }

  /** The parameter as the configuration writes it, never evaluated; null when it is not written. */
  private static String provided(Map<String, ProcessorParameterValue> parameters, String name) {
    ProcessorParameterValue value = parameters.get(name);
    return value == null ? null : value.providedValue();
  }

  private void failed(ComponentLocation location, Throwable e) {
    Shared.warnings(warned, location.getLocation()).warn("automatic", "call", "the automatic events of the call at "
        + location.getLocation() + " could not be written (" + e.getClass().getName() + ")");
  }

  /** For tests: how many targeted requests are waited for. */
  int waiting() {
    synchronized (targeted) {
      return targeted.size();
    }
  }
}
