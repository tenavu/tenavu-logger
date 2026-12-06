/*
 * The cost of one event (design.md, "Light by rule"). Why: the contract asks for a
 * connector that is light at INFO, and this states the figure. Each benchmark does what the
 * operation does after its parameters are evaluated: derive the trace point's fields, build and
 * mask the event, turn it into its JSON line and write it to a logger that drops it. It runs only under the
 * Maven profile bench (docs/performance.md says how); it is not part of the build or of CI.
 *
 * What it does not measure: the appender (the application's log4j2.xml), the evaluation of the
 * default expressions by the runtime, and a level that is not enabled (the operation returns
 * before building anything). The MUnit loop of docs/performance.md covers the runtime's share.
 */
package com.tenavu.logger;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
public class EventBenchmark {

  private static final Warnings WARNINGS = (field, rule, message) -> {
    throw new IllegalStateException("unexpected warning: " + field + " " + rule);
  };
  private static final List<String> HEADERS = List.of("content-type", "accept", "user-agent", "x-correlation-id");
  private static final LogEvent.Context CONTEXT =
      new LogEvent.Context("orders-api", "1.2.3", "test", "3f6c2a1e-9b7d-4c1a-8e2f-0d5b6a7c8e9f", "post:\\orders", true);
  private static final Instant NOW = Instant.parse("2026-12-03T10:15:30Z");

  /** The fields of an HTTP call, as client.end has them. */
  static final Map<String, Object> CALL = call();

  private static Map<String, Object> call() {
    Map<String, Object> call = new LinkedHashMap<>();
    call.put("tenavu.connector", "http");
    call.put("server.service.name", "payments-api");
    call.put("http.response.status_code", 201);
    call.put("tenavu.component.path", "post-orders/processors/1");
    call.put("code.file.path", "orders.xml");
    call.put("code.line.number", 31);
    return call;
  }

  private final ContextReader reader = new ContextReader();
  private final TracePointFields trace = new TracePointFields(reader);
  private final LogEvent events = new LogEvent(Trace.POLICY, WARNINGS);
  private final DiscardingLogger info = new DiscardingLogger(false);
  private final DiscardingLogger debug = new DiscardingLogger(true);
  /** The factory answers the same dropping logger: what is measured is the connector's lookup. */
  private final Categories categories = new Categories(name -> info);
  private Object attributes;
  private ContentReader.Source body;
  /** A debug session that is on with one value of each kind, and the marks of some other executions. */
  private DebugSession session;
  private final BusinessKeys marks = new BusinessKeys();
  private DebugLines debugLines;

  @Setup
  public void setup() {
    attributes = new Attributes.Http("POST", "/orders", "token=abc&q=1")
        .header("client_id", "8f2c41d07a9e4b6c").header("Content-Type", "application/json")
        .header("Accept", "application/json").header("User-Agent", "bench/1.0")
        .header("X-Correlation-Id", "3f6c2a1e-9b7d-4c1a-8e2f-0d5b6a7c8e9f").header("X-Other", "ignored");
    body = new ContentReader.Source(json(4096), "application/json", StandardCharsets.UTF_8);
    Instant now = Instant.now();
    Map<String, String> properties = Map.of(DebugSession.CLIENT_IDS, "client-1", DebugSession.BUSINESS_KEYS,
        "ORDER-8841", DebugSession.CORRELATION_IDS, "corr-1", DebugSession.UNTIL, now.plusSeconds(43_200).toString());
    // The one warning of a session that is on: said at deployment, not per event.
    session = new DebugSession(Instant::now, note -> { });
    session.configure(DebugSession.parse(name -> java.util.Optional.ofNullable(properties.get(name)), now), debug);
    debugLines = new DebugLines(session, marks, reader);
    for (int i = 0; i < 1_000; i++) {
      marks.mark("other-" + i, "client-" + (i + 2), WARNINGS);
    }
  }

  /** About 4 KB of JSON with a few names the policy masks. */
  private static String json(int bytes) {
    StringBuilder text = new StringBuilder("{\"orderId\":\"A-1\",\"customer\":{\"email\":\"jane@example.com\",\"name\":\"Jane\"},\"items\":[");
    int n = 0;
    while (text.length() < bytes - 40) {
      text.append(n++ == 0 ? "" : ",").append("{\"sku\":\"SKU-").append(n).append("\",\"qty\":").append(n % 7 + 1)
          .append(",\"note\":\"a plain note of some length\"}");
    }
    return text.append("]}").toString();
  }

  private LogEvent.Built event(Severity severity, String point, boolean withBody) {
    boolean flow = point.equals("server.start");
    TracePointFields.Derived derived = trace.derive(new TracePointFields.Inputs(point, severity,
        flow ? attributes : null, new TracePointFields.Held(OptionalLong.of(412), "application/json"), null, null,
        null, null, HEADERS, path -> null), WARNINGS);
    LogEvent.Fields fields = new LogEvent.Fields("Order received", "orders.order_received", point, null, null,
        null, withBody ? body : null, null, null, derived);
    return events.build(CONTEXT, severity, fields, NOW);
  }

  /**
   * What every call of an operation does before it knows whether to write: find the logger of the
   * category and check its level, here for server.start.
   */
  @Benchmark
  public boolean loggerOfTheCategory() {
    return Severity.INFO.isEnabled(categories.operation("server.start", null, WARNINGS));
  }

  /** The same with the application's own category, which is checked against the rule. */
  @Benchmark
  public boolean loggerOfTheApplication() {
    return Severity.INFO.isEnabled(categories.operation("internal", "orders.payment", WARNINGS));
  }

  /** The event only, at INFO with a trace point that fills nothing: the floor of the cost. */
  @Benchmark
  public LogEvent.Built infoNoContext() {
    return event(Severity.INFO, "internal", false);
  }

  /** The event only, at INFO, for server.start: method, route, client id, size, media type. */
  @Benchmark
  public LogEvent.Built infoContext() {
    return event(Severity.INFO, "server.start", false);
  }

  @Benchmark
  public long infoNoContextJson() {
    EventWriter.write(info, Severity.INFO, event(Severity.INFO, "internal", false), WARNINGS);
    return info.sink;
  }

  @Benchmark
  public long infoContextJson() {
    EventWriter.write(info, Severity.INFO, event(Severity.INFO, "server.start", false), WARNINGS);
    return info.sink;
  }

  /**
   * The gate of the debug session with none on, then the event: infoContextJson with what the
   * operation does first, one read of a flag.
   */
  @Benchmark
  public long infoContextJsonNoSession() {
    if (DebugSession.NONE.open()) {
      throw new IllegalStateException("a session that was never configured is off");
    }
    EventWriter.write(info, Severity.INFO, event(Severity.INFO, "server.start", false), WARNINGS);
    return info.sink;
  }

  /**
   * A session on and a request that matches nothing, as the operation does it for a server.start:
   * the gate, the read of the client_id header, the lookup of the key, the match, then the event.
   */
  @Benchmark
  public long infoContextJsonSessionNoMatch() {
    if (session.open()) {
      debugLines.markClient("server.start", "event-1", attributes, WARNINGS);
      String key = marks.find("event-1");
      if (session.match(CONTEXT.correlationId(), key, marks, "event-1") != null) {
        throw new IllegalStateException("this request matches nothing");
      }
    }
    EventWriter.write(info, Severity.INFO, event(Severity.INFO, "server.start", false), WARNINGS);
    return info.sink;
  }

  /** What the session adds to an event it does not match, alone: the gate, the key lookup and the match. */
  @Benchmark
  public boolean gateAndMatchNoMatch() {
    return session.open() && session.match(CONTEXT.correlationId(), marks.find("event-1"), marks, "event-1") != null;
  }

  /** The read of the client_id header at a server.start, with a client id the session does not hold. */
  @Benchmark
  public String markClientNoMatch() {
    debugLines.markClient("server.start", "event-1", attributes, WARNINGS);
    return marks.client("event-1");
  }

  /** server.start at DEBUG: the listed headers, the query and a masked 4 KB payload. */
  @Benchmark
  public long debugHeadersPayloadJson() {
    EventWriter.write(debug, Severity.DEBUG, event(Severity.DEBUG, "server.start", true), WARNINGS);
    return debug.sink;
  }

  /** An end with no summary: what the two cases below are compared with. */
  @Benchmark
  public long endJson() {
    return end(null);
  }

  /** server.end with the summary of 3 stages and 3 calls: built, masked and written. */
  @Benchmark
  public long endSummaryJson() {
    return end(recorded(3));
  }

  /** server.end with a full summary, 20 stages and 20 calls: about 5 KB, under the size limit. */
  @Benchmark
  public long endFullSummaryJson() {
    return end(recorded(20));
  }

  private static Summary recorded(int entries) {
    Summary summary = new Summary();
    for (int i = 0; i < entries; i++) {
      summary.stage("stage_" + i);
      summary.call(Summary.entry(CALL, 12L, null));
    }
    return summary;
  }

  /** As the operation: the summary is made from the record, then masked with the event. */
  private long end(Summary recorded) {
    TracePointFields.Derived derived = trace.derive(new TracePointFields.Inputs("server.end", Severity.INFO,
        null, new TracePointFields.Held(OptionalLong.of(412), "application/json"), null, 201,
        890L, null, HEADERS, path -> null), WARNINGS);
    LogEvent.Fields fields = new LogEvent.Fields("Order answered", null, "server.end", null, null, null, null,
        null, null, derived, recorded == null ? null : Summary.of(recorded, null, path -> null));
    EventWriter.write(info, Severity.INFO, events.build(CONTEXT, Severity.INFO, fields, NOW), WARNINGS);
    return info.sink;
  }
}
