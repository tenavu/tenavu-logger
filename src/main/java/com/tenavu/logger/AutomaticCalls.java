/*
 * The automatic events of outbound calls (contract section 1, "Automatic events", "Calls"), from a
 * processor interceptor: what log-request writes around the same call, built by OutboundCall. The
 * runtime shares one interceptor among executions, so the state of a call lives in what around
 * returns. Only the extra line of a matched debug session reads the payload (never consuming a
 * stream); nothing else does, changes the event or the parameters, or touches the result.
 * What can go wrong: nothing is thrown; what cannot be read or written is left out, with a
 * warning, and the call goes on as it would.
 */
package com.tenavu.logger;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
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

  /** The scopes running, and the targeted requests waited for. */
  static final int LIMIT = 10_000;
  private static final String TARGET = "target";

  /** Whether a global name is a flow or a sub-flow; none until set, so no handler's name is written. */
  private java.util.function.Predicate<String> flows = name -> false;
  private final Shared.Loaded loaded;
  private final Set<String> connectors;
  private final Function<String, java.util.Optional<String>> property;
  /** Internal API, for the declared attributes type of an operation (ADR 9). */
  private final Supplier<? extends Iterable<ExtensionModel>> extensions;
  private final BusinessKeys keys;
  private final Categories categories;
  /** Where the calls of an execution are recorded for its summary. */
  private final FlowStarts starts;
  private final CallFields callFields = new CallFields(new ContextReader());
  private final DebugSession debug;
  private final Set<String> warned = ConcurrentHashMap.newKeySet();
  /** A component's parameters as the configuration has them, defaults included; empty when unreadable. */
  private final Function<ComponentLocation, Map<?, ?>> configured;
  /** What a component's XML writes, without the defaults; empty when unreadable. */
  private final Function<ComponentLocation, Map<?, ?>> written;
  /** Whether what the operation at a location sends is the payload, as the configuration has it (defaults too). */
  private final Map<String, Boolean> sendsPayload = new ConcurrentHashMap<>();
  /** Whether the sending parameter of the operation at a location is written as the literal #[payload]. */
  private final Map<String, Boolean> writesPayload = new ConcurrentHashMap<>();
  /** One rule per operation the configuration uses. */
  private final Map<String, AttributesRule> rules = new ConcurrentHashMap<>();
  /**
   * For each log-request running, by the id of its event: the ids the processors written inside it
   * run under, which are children of that id. Removed when the scope ends.
   */
  private final Map<String, Set<String>> scopes = bounded();
  /**
   * The status of each targeted http:request in progress, by event id and location, oldest first: a
   * location can run again under one event id (a foreach, a sub-flow called twice).
   */
  private final Map<String, java.util.ArrayDeque<Status>> targeted = bounded();
  /** Runs a task once after the fallback time, on the JDK's own scheduler. */
  private final Consumer<Runnable> later;

  /** What the HTTP connector notifies of one response. */
  private static final class Status {
    private Integer code;
    /** What writes the end of a call that completed before the notification; taken once. */
    private Consumer<Integer> pending;

    synchronized Integer code() {
      return code;
    }

    /** The notification: gives the writer waiting for it, if any, to the caller, which must run it. */
    synchronized Consumer<Integer> arrive(Integer notified) {
      code = notified;
      Consumer<Integer> writer = pending;
      pending = null;
      return writer;
    }

    /** The call completed: waits for the notification, unless it already came (then false). */
    synchronized boolean await(Consumer<Integer> writer) {
      if (code != null) {
        return false;
      }
      pending = writer;
      return true;
    }

    /** The time is up: the writer still waiting, if any, to be run by the caller. */
    synchronized Consumer<Integer> expire() {
      Consumer<Integer> writer = pending;
      pending = null;
      return writer;
    }
  }

  /** How long a completed targeted call waits for the status before its end is written without it. */
  static final long FALLBACK_MILLIS = 1_000;

  AutomaticCalls(Shared.Loaded loaded, Set<String> connectors, Function<String, java.util.Optional<String>> property,
      Supplier<? extends Iterable<ExtensionModel>> extensions, Function<ComponentLocation, Map<?, ?>> configured,
      BusinessKeys keys, Categories categories, FlowStarts starts) {
    this(loaded, connectors, property, extensions, configured, keys, categories, starts, DebugSession.NONE);
  }

  AutomaticCalls(Shared.Loaded loaded, Set<String> connectors, Function<String, java.util.Optional<String>> property,
      Supplier<? extends Iterable<ExtensionModel>> extensions, Function<ComponentLocation, Map<?, ?>> configured,
      BusinessKeys keys, Categories categories, FlowStarts starts, DebugSession debug) {
    this(loaded, connectors, property, extensions, configured, configured, keys, categories, starts, debug);
  }

  /**
   * {@code debug} is the application's debug session: its extra lines for the executions it matches;
   * {@code written} is what the XML of a component writes, which decides the payload of an automatic
   * client.start.
   */
  AutomaticCalls(Shared.Loaded loaded, Set<String> connectors, Function<String, java.util.Optional<String>> property,
      Supplier<? extends Iterable<ExtensionModel>> extensions, Function<ComponentLocation, Map<?, ?>> configured,
      Function<ComponentLocation, Map<?, ?>> written, BusinessKeys keys, Categories categories, FlowStarts starts,
      DebugSession debug) {
    this(loaded, connectors, property, extensions, configured, written, keys, categories, starts, debug,
        task -> CompletableFuture.delayedExecutor(FALLBACK_MILLIS, TimeUnit.MILLISECONDS).execute(task));
  }

  /** {@code later} runs a task once, after the fallback time (a hook for tests). */
  AutomaticCalls(Shared.Loaded loaded, Set<String> connectors, Function<String, java.util.Optional<String>> property,
      Supplier<? extends Iterable<ExtensionModel>> extensions, Function<ComponentLocation, Map<?, ?>> configured,
      Function<ComponentLocation, Map<?, ?>> written, BusinessKeys keys, Categories categories, FlowStarts starts,
      DebugSession debug, Consumer<Runnable> later) {
    this.later = later;
    this.debug = debug;
    this.written = written;
    this.starts = starts;
    this.loaded = loaded;
    this.connectors = connectors;
    this.property = property;
    this.extensions = extensions;
    this.configured = configured;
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
        .map(typed -> isScope(typed.getIdentifier()))
        .orElse(false);
  }

  /** Whether the component is a log-request. */
  static boolean isScope(ComponentLocation location) {
    return isScope(location.getComponentIdentifier().getIdentifier());
  }

  private static boolean isScope(ComponentIdentifier identifier) {
    return "tenavu-logger".equals(identifier.getNamespace()) && "log-request".equals(identifier.getName());
  }

  /** A processor of a log-request runs under this event id: the scope's calls and what it references. */
  void scope(String eventId) {
    String running = FlowStarts.parent(eventId);
    if (running == null) {
      return;
    }
    boolean full;
    synchronized (scopes) {
      full = !scopes.containsKey(running) && scopes.size() >= LIMIT;
      scopes.computeIfAbsent(running, key -> new HashSet<>(2)).add(eventId);
    }
    if (full) {
      Shared.warnings(warned, "log-request").warn("automatic", "scopes-full", "more than " + LIMIT
          + " log-request are running: a call inside the eldest can have automatic events as well");
    }
  }

  /** The log-request at this event ended, however it ended. */
  void scopeEnded(String eventId) {
    synchronized (scopes) {
      scopes.remove(eventId);
    }
  }

  private boolean wrapped(String eventId) {
    synchronized (scopes) {
      if (scopes.isEmpty()) {
        return false;
      }
      for (String id = eventId; id != null; id = FlowStarts.parent(id)) {
        String parent = FlowStarts.parent(id);
        if (parent != null && scopes.getOrDefault(parent, Set.of()).contains(id)) {
          return true;
        }
      }
      return false;
    }
  }

  /** For the flow name of a call in a global error handler (HandlerFlow). */
  AutomaticCalls flows(java.util.function.Predicate<String> flows) {
    this.flows = flows;
    return this;
  }

  /** Runs the call between its events. */
  CompletableFuture<InterceptionEvent> around(ComponentLocation location,
      Map<String, ProcessorParameterValue> parameters, InterceptionEvent event, InterceptionAction action) {
    Call call = null;
    try {
      if (loaded.usable() && !wrapped(event.getContext().getId())) {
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
    Status status = null;
    synchronized (targeted) {
      java.util.ArrayDeque<Status> running = targeted.isEmpty() ? null : targeted.get(eventId + ' ' + location);
      if (running != null) {
        // The oldest call of that place still without its notification.
        for (Status candidate : running) {
          if (candidate.code() == null) {
            status = candidate;
            break;
          }
        }
      }
    }
    if (status != null && new ContextReader().read(data, "getStatusCode", "http.response.status_code",
        Shared.warnings(warned, location)) instanceof Integer code) {
      // The call may have completed already and wait for this: then its end is written here, once.
      Consumer<Integer> writer = status.arrive(code);
      if (writer != null) {
        writer.accept(code);
      }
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
    /** This call's own entry in targeted; null without one. */
    private final Status mine;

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
        mine = new Status();
        synchronized (targeted) {
          targeted.computeIfAbsent(waiting, key -> new java.util.ArrayDeque<>(2)).addLast(mine);
        }
      } else {
        waiting = null;
        mine = null;
      }
      CallFields.Target called = new CallFields.Target(connector, operation,
          new TracePointFields.Place(location.getFileName().orElse(null), location.getLineInFile().orElse(null),
              location.getLocation()),
          publish, rule(connector, operation), false);
      // The size and media type of what is sent are the payload's only when it is what is sent.
      boolean sends = sendsPayload(location, connector, operation);
      TracePointFields.Held held = sends ? LogOperations.held(message.getPayload()) : TracePointFields.Held.NONE;
      String key = keys.find(event.getContext().getId());
      LogEvent.Context context = loaded.context(event.getCorrelationId(),
          HandlerFlow.name(location, () -> event.getError().orElse(null), flows),
          key == null ? TracePointFields.Trail.NONE : new TracePointFields.Trail(key, false));
      DebugSession.Probe probe = debug.probe(event.getCorrelationId(), key, keys, event.getContext().getId());
      // Only for the extra line of a matched execution, after the gate and the cap, and only when what
      // is sent is the literal #[payload] as the XML writes it; neither the payload nor the XML is
      // looked at before. The connector's own events never read it, as no level of theirs is DEBUG.
      Supplier<ContentReader.Source> sent = probe == DebugSession.Probe.OFF ? null
          : () -> writesPayload(location, connector, operation) ? LogOperations.source(message.getPayload()) : null;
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
          callFields,
          loaded.settings().summary()
              ? OutboundCall.Calls.of(starts, event.getContext().getId(), warnings)
              : OutboundCall.Calls.NONE,
          probe, sent);
      events.started();
      // Started after the first event, so its logging is not counted.
      this.start = System.nanoTime();
    }

    private void complete(InterceptionEvent result, Throwable thrown) {
      boolean handed = false;
      try {
        // A failed operation can complete with neither a result nor an error (CE 4.9.0).
        boolean failure = thrown != null || result == null;
        Status notified = null;
        if (waiting != null) {
          // An entry the bounded map dropped can no longer be notified: it is not waited for.
          notified = registered() && !failure ? mine : null;
          if (failure) {
            unregister();
          }
        }
        if (failure) {
          events.failed(thrown instanceof CompletionException && thrown.getCause() != null ? thrown.getCause()
              : thrown, start);
          return;
        }
        Result<Object, Object> output = result(result.getMessage());
        Integer code = notified == null ? null : notified.code();
        if (notified == null || code != null) {
          unregister();
          events.succeeded(output, payloadBefore, code, start);
          return;
        }
        // The notification can come after the operation completes: the end waits for it, once.
        Long duration = events.recorded(output, payloadBefore, start);
        Status waited = notified;
        Consumer<Integer> end = status -> {
          try {
            events.succeededLater(output, payloadBefore, status, duration);
          } catch (RuntimeException | StackOverflowError | LinkageError e) {
            failed(location, e);
          } finally {
            unregister();
          }
        };
        handed = true;
        if (waited.await(end)) {
          Runnable fallback = () -> {
            Consumer<Integer> writer = waited.expire();
            if (writer != null) {
              writer.accept(null);
            }
          };
          try {
            later.accept(fallback);
          } catch (RuntimeException | StackOverflowError | LinkageError e) {
            // No timer: the end is written now, without status, rather than never.
            failed(location, e);
            fallback.run();
          }
        } else {
          end.accept(waited.code());
        }
      } catch (RuntimeException | StackOverflowError | LinkageError e) {
        failed(location, e);
        if (!handed) {
          unregister();
        }
      }
    }

    private void unregister() {
      if (waiting != null) {
        synchronized (targeted) {
          java.util.ArrayDeque<Status> running = targeted.get(waiting);
          if (running != null) {
            // Only this call's own entry, never another call's of the same place.
            running.removeIf(status -> status == mine);
            if (running.isEmpty()) {
              targeted.remove(waiting);
            }
          }
        }
      }
    }

    private boolean registered() {
      synchronized (targeted) {
        java.util.ArrayDeque<Status> running = targeted.get(waiting);
        return running != null && running.stream().anyMatch(status -> status == mine);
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
        // For the extra line of a debug session, which reads the payload by its media type.
        result.mediaType(payload.getDataType().getMediaType());
      }
      if (message.getAttributes() != null) {
        result.attributes(message.getAttributes().getValue());
      }
      return result.build();
    }
  }

  private boolean sendsPayload(ComponentLocation location, String connector, String operation) {
    String parameter = AutomaticEvents.sent(connector, operation);
    return parameter != null && sendsPayload.computeIfAbsent(location.getLocation(), key -> {
      try {
        Object value = configured.apply(location).get(parameter);
        return value != null && "#[payload]".equals(value.toString());
      } catch (RuntimeException | LinkageError e) {
        return false;
      }
    });
  }

  /** The parameter is written, as the literal expression and not as its default (the debug session's rule). */
  private boolean writesPayload(ComponentLocation location, String connector, String operation) {
    String parameter = AutomaticEvents.sent(connector, operation);
    return parameter != null && writesPayload.computeIfAbsent(location.getLocation(), key -> {
      try {
        Object value = written.apply(location).get(parameter);
        return AutomaticEvents.sendsPayload(connector, operation, value == null ? null : value.toString());
      } catch (RuntimeException | LinkageError e) {
        return false;
      }
    });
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
      return targeted.values().stream().mapToInt(java.util.ArrayDeque::size).sum();
    }
  }
}
