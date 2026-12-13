/*
 * Runs one made-up execution through the code of the events, and writes none of them. Why: the
 * first event of a Java process loads a few hundred classes, the JSON library's among them; without
 * this they are loaded while the first caller waits for an answer (docs/performance.md, "The first
 * request, with the first event prepared at the deployment"). Everything it uses is its own: no
 * state, setting or policy of the application is read or changed. What can go wrong: a failure is
 * warned about and the application still deploys.
 */
package com.tenavu.logger;

import com.tenavu.logger.internal.policy.DataPolicy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.function.Supplier;

import org.mule.runtime.extension.api.runtime.operation.Result;

/** The first use of the event code, at the deployment. */
final class Preparation {

  private static final String ID = "prepare";
  private static final String FLOW = "prepare";
  private static final String JSON = "application/json";
  private static final String KEY = "PREPARE-1";

  /**
   * The event code goes on after a failure and only warns. Nothing made up here should warn, so a
   * warning stops the preparation, and {@link #run()} says so.
   */
  static final Warnings STOPS = (field, rule, message) -> {
    throw new IllegalStateException(message);
  };

  private Preparation() {
  }

  /** Once for each application; never fails. */
  static void run() {
    run(Preparation::events);
  }

  /** {@code events} is what is run, apart so that a test can make it fail. */
  static void run(Supplier<List<String>> events) {
    try {
      Shared.LOG.debug("tenavu-logger: the first event is prepared, {} built and not written", events.get().size());
    } catch (RuntimeException | StackOverflowError | LinkageError e) {
      // The class only, as every warning of this extension.
      Shared.warn("tenavu-logger: events are still written, the first one may take longer: preparing for it failed ({})",
          e.getClass().getName());
    }
  }

  /** The lines of the made-up execution: its start, an event, an outbound call and its end with the summary. */
  static List<String> events() {
    Warnings warnings = STOPS;
    DataPolicy policy = DataPolicy.core();
    FlowStarts starts = new FlowStarts(System::nanoTime);
    BusinessKeys keys = new BusinessKeys();
    ContextReader reader = new ContextReader();
    TracePointFields points = new TracePointFields(reader);
    LogEvent builder = new LogEvent(policy, warnings);
    List<String> lines = new ArrayList<>();
    starts.start(ID, warnings);
    starts.stage(ID, "prepare", warnings);

    ContentReader.Source content = new ContentReader.Source("{\"orderId\": \"" + KEY + "\"}", JSON,
        StandardCharsets.UTF_8);
    ContentReader.Source key = new ContentReader.Source("\"" + KEY + "\"", JSON, StandardCharsets.UTF_8);
    TracePointFields.Held held = new TracePointFields.Held(OptionalLong.of(2), JSON);
    TracePointFields.Trail trail =
        points.trail(ID, TracePoints.SERVER_START, key, null, false, keys, policy, warnings);
    LogEvent.Context context = new LogEvent.Context(FLOW, null, FLOW, ID, FLOW, false, null, trail);
    lines.add(line(builder, context, TracePoints.SERVER_START, content,
        derived(points, TracePoints.SERVER_START, held, null, null, warnings), null));
    lines.add(line(builder, context, TracePoints.INTERNAL, null,
        derived(points, TracePoints.INTERNAL, held, null, null, warnings), null));

    call(builder, context, warnings, reader, held, OutboundCall.Calls.of(starts, ID, warnings), lines);

    FlowStarts.Ended ended = starts.take(ID);
    Map<String, Object> summary = Summary.of(ended.summary(), null, null);
    lines.add(line(builder, context, TracePoints.SERVER_END, null,
        derived(points, TracePoints.SERVER_END, held, 200, ended.durationMs(), warnings), summary));
    keys.end(ID);
    // The functions keep a policy of their own.
    if (new TraceFunctions().businessHeaders(KEY).isEmpty()) {
      throw new IllegalStateException("the business key could not be sent");
    }
    return lines;
  }

  private static TracePointFields.Derived derived(TracePointFields points, String point, TracePointFields.Held held,
      Integer status, Long durationMs, Warnings warnings) {
    return points.derive(new TracePointFields.Inputs(point, Severity.INFO, null, held, null, status, durationMs,
        null, List.of(), null, null), warnings);
  }

  private static String line(LogEvent builder, LogEvent.Context context, String point, ContentReader.Source content,
      TracePointFields.Derived derived, Map<String, Object> summary) {
    return builder.line(context, Severity.INFO, new LogEvent.Fields("Prepared", "tenavu.prepare", point, null, null,
        content, null, Map.of("prepare.key", KEY), null, derived, summary), Instant.now());
  }

  private static void call(LogEvent builder, LogEvent.Context context, Warnings warnings, ContextReader reader,
      TracePointFields.Held held, OutboundCall.Calls calls, List<String> lines) {
    CallFields.Target target = new CallFields.Target("http", "request", null, false, AttributesRule.HTTP_ONLY, false);
    OutboundCall call = new OutboundCall(builder, context, warnings, new OutboundCall.Sink() {
      @Override
      public boolean isEnabled(Severity severity) {
        return true;
      }

      @Override
      public void write(Severity severity, LogEvent.Built event) {
        lines.add(event.json());
      }
    }, Severity.INFO, new OutboundCall.Parameters(null, null, null, null, "prepare", null, held, target, List.of()),
        new CallFields(reader), calls);
    call.started();
    call.succeeded(Result.builder().output("{}").build(), null, 200, System.nanoTime());
  }
}
