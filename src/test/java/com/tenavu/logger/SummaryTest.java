/*
 * The record of an execution for its summary, without a runtime: the limits, the bound across
 * executions, a call that cannot be read and the property off. The map of starts, the record,
 * the scope's recording and the event builder are real. Each test is named after a scenario of
 * the execution-summary spec; the applications of
 * tenavu/tenavu-tests, src/it/tenavu-logger, prove the rest in a runtime.
 */
package com.tenavu.logger;

import static com.tenavu.logger.Fakes.proxy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenavu.logger.internal.policy.DataPolicy;

import java.net.URL;
import java.net.URLClassLoader;
import java.time.Instant;
import org.mule.runtime.api.event.EventContext;
import org.mule.runtime.api.interception.InterceptionAction;
import org.mule.runtime.api.interception.InterceptionEvent;
import java.util.concurrent.CompletableFuture;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.runtime.extension.api.runtime.operation.Result;
import org.mule.runtime.extension.api.runtime.process.CompletionCallback;
import org.mule.runtime.extension.api.runtime.route.Chain;

class SummaryTest {

  private static final DataPolicy POLICY =
      DataPolicy.load(new URLClassLoader(new URL[0], null), name -> Optional.empty());

  private final List<String> warnings = new ArrayList<>();
  private final Warnings sink = (field, rule, message) -> warnings.add(field + "|" + rule + "|" + message);
  private final FlowStarts starts = new FlowStarts(System::nanoTime);

  /** The summary the end of this event would carry, before the data policy. */
  private Map<String, Object> end(String eventId) {
    FlowStarts.Ended ended = starts.take(eventId);
    return ended.carries() ? Summary.of(ended.summary(), null, path -> null) : null;
  }

  private static Map<String, Object> call(int line, String errorType) {
    return Summary.entry(Map.of("tenavu.connector", "http", "code.line.number", line), 1L, errorType);
  }

  private static List<Object> values(Map<String, Object> summary, String part, String key) {
    return ((List<?>) summary.get(part)).stream().<Object>map(entry -> ((Map<?, ?>) entry).get(key)).toList();
  }

  @Test
  @DisplayName("Twenty five")
  void twentyFive() {
    starts.start("e", sink);
    for (int i = 1; i <= 25; i++) {
      starts.stage("e", "stage_" + i, sink);
      starts.call("e", call(i, null), sink);
    }
    Map<String, Object> summary = end("e");
    assertEquals(IntStream.rangeClosed(1, 20).mapToObj(i -> "stage_" + i).toList(), summary.get("stages"));
    assertEquals(IntStream.rangeClosed(1, 20).<Object>mapToObj(Integer::valueOf).toList(),
        values(summary, "calls", "code.line.number"));
    assertEquals(5, summary.get("stages_omitted"));
    assertEquals(5, summary.get("calls_omitted"));
    assertEquals(0, starts.held());
  }

  @Test
  @DisplayName("Late failure")
  void lateFailure() {
    starts.start("e", sink);
    for (int i = 1; i <= 25; i++) {
      starts.call("e", call(i, i == 25 ? "HTTP:TIMEOUT" : null), sink);
    }
    Map<String, Object> summary = end("e");
    List<Object> lines = values(summary, "calls", "code.line.number");
    assertEquals(20, lines.size());
    // The latest successful one kept made room, and the failed one goes last.
    assertEquals(19, lines.get(18));
    assertEquals(25, lines.get(19));
    assertEquals("HTTP:TIMEOUT", values(summary, "calls", "error.type").get(19));
    assertEquals(5, summary.get("calls_omitted"));
  }

  @Test
  @DisplayName("Repeated stage")
  void repeatedStage() {
    starts.start("e", sink);
    for (String stage : new String[] {"received", "received", "charged", "received", null, "", "received"}) {
      starts.stage("e", stage, sink);
    }
    // A long one repeated is counted once too.
    starts.stage("e", "s".repeat(65), sink);
    starts.stage("e", "s".repeat(65), sink);
    Map<String, Object> summary = end("e");
    assertEquals(List.of("received", "charged", "received"), summary.get("stages"));
    assertEquals(1, summary.get("stages_omitted"));
  }

  @Test
  @DisplayName("Long peer name")
  void longPeerName() {
    starts.start("e", sink);
    starts.call("e", Summary.entry(Map.of("tenavu.connector", "http", "server.service.name", "p".repeat(100),
        "code.file.path", "orders.xml", "code.line.number", 3), 7L, null), sink);
    // 64 code points stay, also when they take 128 chars.
    starts.call("e", Summary.entry(Map.of("server.service.name", "😀".repeat(64)), null, null), sink);
    Map<String, Object> summary = end("e");
    assertEquals(Map.of("tenavu.connector", "http", "code.file.path", "orders.xml", "code.line.number", 3,
        "tenavu.duration_ms", 7L), ((List<?>) summary.get("calls")).get(0));
    assertEquals("😀".repeat(64), values(summary, "calls", "server.service.name").get(1));
  }

  @Test
  @DisplayName("Released")
  void released() {
    for (int i = 0; i <= FlowStarts.ENTRIES; i++) {
      starts.start("e" + i, sink);
      starts.stage("e" + i, "received", sink);
      starts.call("e" + i, call(1, null), sink);
      assertEquals(2, starts.held());
      assertTrue(end("e" + i) != null);
    }
    assertEquals(0, starts.held());
    assertEquals(0, starts.size());
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Ends that never come")
  void endsThatNeverCome() {
    // 40 entries for each execution: the 501st passes the bound.
    for (int e = 0; e <= FlowStarts.ENTRIES / 40 + 1; e++) {
      starts.start("e" + e, sink);
      for (int i = 0; i < 20; i++) {
        starts.stage("e" + e, "stage_" + i, sink);
        starts.call("e" + e, call(i, null), sink);
      }
      assertTrue(starts.held() <= FlowStarts.ENTRIES, "held " + starts.held());
    }
    assertEquals(1, warnings.size(), warnings.toString());
    assertTrue(warnings.get(0).startsWith("summary|full|"), warnings.get(0));
    // The eldest has no summary, and records no more, not even after a second start.
    starts.start("e0", sink);
    starts.stage("e0", "again", sink);
    FlowStarts.Ended eldest = starts.take("e0");
    assertTrue(eldest.durationMs() != null && !eldest.carries());
    starts.start("later", sink);
    starts.stage("later", "received", sink);
    assertEquals(List.of("received"), end("later").get("stages"));
  }

  @Test
  @DisplayName("Ends that never come: a record goes with the start the map drops")
  void droppedStart() {
    starts.start("e", sink);
    starts.stage("e", "received", sink);
    for (int i = 0; i < FlowStarts.LIMIT; i++) {
      starts.start("other-" + i, sink);
    }
    assertEquals(0, starts.held());
    // A new start does not begin a summary of part of the execution.
    starts.start("e", sink);
    starts.stage("e", "late", sink);
    assertFalse(starts.take("e").carries());
  }

  @Test
  @DisplayName("Own start in a referenced flow, Second start, Two ends: one record for the execution")
  void oneRecord() {
    starts.start("uuid", sink);
    starts.stage("uuid", "before", sink);
    // A referenced flow with its own start: recorded under the outermost start.
    starts.start("uuid_1", sink);
    starts.stage("uuid_1", "inside", sink);
    starts.start("uuid", sink);
    FlowStarts.Ended inner = starts.take("uuid_1");
    assertTrue(inner.carries());
    assertEquals(List.of("before", "inside"), Summary.of(inner.summary(), null, path -> null).get("stages"));
    // The execution had its summary: nothing more is recorded or carried.
    starts.stage("uuid", "after", sink);
    assertFalse(starts.recording("uuid"));
    assertFalse(starts.take("uuid").carries());
    starts.start("uuid", sink);
    starts.stage("uuid", "again", sink);
    assertFalse(starts.take("uuid").carries());
    assertEquals(0, starts.held());
  }

  @Test
  void referencedFlowsWithTheirOwnStartAndNoneInTheCaller() {
    starts.start("uuid_1", sink);
    starts.stage("uuid_1", "first", sink);
    assertTrue(starts.take("uuid_1").carries());
    // The execution had its summary: a later referenced flow of the same one has none.
    starts.start("uuid_2", sink);
    starts.stage("uuid_2", "second", sink);
    FlowStarts.Ended second = starts.take("uuid_2");
    assertFalse(second.carries());
    assertNull(second.summary());
    assertEquals(0, starts.held());
  }

  @Test
  void aStartMadeBeforeTheEndGivesNoSecondSummary() {
    starts.start("uuid", sink);
    starts.start("uuid_1", sink);
    starts.stage("uuid", "before", sink);
    assertTrue(starts.take("uuid").carries());
    // The child's start is now the outermost one held: the execution had its summary all the same.
    starts.stage("uuid_1", "after", sink);
    assertFalse(starts.recording("uuid_1"));
    assertEquals(0, starts.held());
    FlowStarts.Ended child = starts.take("uuid_1");
    assertTrue(child.durationMs() != null);
    assertFalse(child.carries());
  }

  @Test
  void aStartMadeBeforeTheEvictionGivesNoSummary() {
    starts.start("uuid", sink);
    starts.stage("uuid", "before", sink);
    starts.start("uuid_1", sink);
    for (int i = 1; i < FlowStarts.LIMIT; i++) {
      starts.start("other-" + i, sink);
    }
    // The execution's start, the eldest, is gone with its record; the child's is held.
    assertEquals(FlowStarts.LIMIT, starts.size());
    assertEquals(0, starts.held());
    starts.stage("uuid_1", "after", sink);
    assertEquals(0, starts.held());
    FlowStarts.Ended child = starts.take("uuid_1");
    assertTrue(child.durationMs() != null);
    assertFalse(child.carries());
  }

  /** More executions than are remembered have their summary: what only the memory knew is gone. */
  private void manyOthersEnd() {
    for (int i = 0; i <= FlowStarts.DONE_LIMIT; i++) {
      starts.start("later-" + i, sink);
      starts.take("later-" + i);
    }
  }

  /** The execution under this id records and carries no more. */
  private void assertNoSecondSummary(String eventId) {
    int held = starts.held();
    starts.stage(eventId, "after", sink);
    starts.call(eventId, call(1, null), sink);
    assertFalse(starts.recording(eventId));
    assertEquals(held, starts.held());
    FlowStarts.Ended ended = starts.take(eventId);
    assertTrue(ended.durationMs() != null);
    assertFalse(ended.carries());
  }

  @Test
  void theOuterStartAnInnerEndCarriedStaysClosed() {
    starts.start("uuid", sink);
    starts.start("uuid_1", sink);
    starts.stage("uuid", "before", sink);
    assertTrue(starts.take("uuid_1").carries());
    manyOthersEnd();
    assertNoSecondSummary("uuid");
  }

  @Test
  void aRecordTheEntriesBoundDroppedStaysClosed() {
    starts.start("uuid", sink);
    starts.stage("uuid", "before", sink);
    for (int e = 0; e <= FlowStarts.ENTRIES / 40; e++) {
      starts.start("full-" + e, sink);
      for (int i = 0; i < 20; i++) {
        starts.stage("full-" + e, "stage_" + i, sink);
        starts.call("full-" + e, call(i, null), sink);
      }
    }
    assertEquals(1, warnings.size(), warnings.toString());
    manyOthersEnd();
    assertNoSecondSummary("uuid");
  }

  @Test
  void aLostSummaryStaysClosed() {
    starts.start("uuid", sink);
    starts.stage("uuid", "before", sink);
    starts.lose("uuid");
    manyOthersEnd();
    assertNoSecondSummary("uuid");
  }

  @Test
  void aStartHeldApartFromTheClosedOneStaysClosed() {
    starts.start("uuid", sink);
    starts.start("uuid_1", sink);
    starts.stage("uuid", "before", sink);
    assertTrue(starts.take("uuid").carries());
    manyOthersEnd();
    // One made now, while another of the execution is still held, is closed too.
    starts.start("uuid_2", sink);
    assertNoSecondSummary("uuid_2");
    assertNoSecondSummary("uuid_1");
    // Nothing is left of an execution with no start.
    assertEquals(0, starts.size());
    assertEquals(0, starts.executions());
  }

  @Test
  void longStagesAreNotMistakenForOthers() {
    starts.start("e", sink);
    String longOne = "Aa" + "s".repeat(64);
    // Same length and hash as the one before, and a short one spelled as a length and a hash.
    String sameHash = "BB" + "s".repeat(64);
    assertEquals(longOne.hashCode(), sameHash.hashCode());
    starts.stage("e", longOne, sink);
    starts.stage("e", sameHash, sink);
    starts.stage("e", sameHash.length() + "#" + sameHash.hashCode(), sink);
    Map<String, Object> summary = end("e");
    assertEquals(List.of(sameHash.length() + "#" + sameHash.hashCode()), summary.get("stages"));
    assertEquals(2, summary.get("stages_omitted"));
  }

  /** A result that counts, or fails, each read of its attributes. */
  private static Result<Object, Object> result(AtomicInteger reads, RuntimeException failure) {
    return new Result<>() {
      @Override
      public Optional<Object> getAttributes() {
        reads.incrementAndGet();
        if (failure != null) {
          throw failure;
        }
        return Optional.of(new Attributes.Response(201));
      }
    };
  }

  @SuppressWarnings("rawtypes")
  private static Chain returning(Result<Object, Object> result) {
    return proxyChain((success, error) -> success.accept(result));
  }

  @SuppressWarnings("rawtypes")
  private static Chain proxyChain(BiConsumer<Consumer<Result>, BiConsumer<Throwable, Result>> run) {
    return new Chain() {
      @Override
      public void process(Consumer<Result> success, BiConsumer<Throwable, Result> error) {
        run.accept(success, error);
      }

      @Override
      public void process(Object payload, Object attributes, Consumer<Result> success,
          BiConsumer<Throwable, Result> error) {
        throw new UnsupportedOperationException();
      }

      @Override
      public void process(Result input, Consumer<Result> success, BiConsumer<Throwable, Result> error) {
        throw new UnsupportedOperationException();
      }
    };
  }

  /** The scope around an http:request whose events are at a disabled level. */
  private OutboundCall disabled(OutboundCall.Calls calls, List<String> lines) {
    LogEvent.Context context = new LogEvent.Context("orders-api", null, "test", "c-1", "orders-flow", false);
    OutboundCall.Sink nothing = new OutboundCall.Sink() {
      @Override
      public boolean isEnabled(Severity severity) {
        return false;
      }

      @Override
      public void write(Severity severity, LogEvent.Built event) {
        lines.add(event.json());
      }
    };
    return new OutboundCall(new LogEvent(POLICY, sink), context, sink, nothing, Severity.INFO,
        new OutboundCall.Parameters(null, null, null, null, null, null, null,
            new CallFields.Target("http", "request", null, false, AttributesRule.HTTP_ONLY, false), null),
        new CallFields(new ContextReader()), calls);
  }

  private static final class Ending implements CompletionCallback<Object, Object> {
    private Result<Object, Object> result;

    @Override
    public void success(Result<Object, Object> value) {
      result = value;
    }

    @Override
    public void error(Throwable value) {
      throw new AssertionError(value);
    }
  }

  @Test
  @DisplayName("Calls at WARN: the call is read and recorded when nothing of it is written")
  void recordedBelowTheLevel() {
    starts.start("e", sink);
    List<String> lines = new ArrayList<>();
    disabled(OutboundCall.Calls.of(starts, "e", sink), lines)
        .run(returning(result(new AtomicInteger(), null)), new Ending());
    assertEquals(List.of(), lines);
    Map<String, Object> summary = end("e");
    assertEquals(List.of(201), values(summary, "calls", "http.response.status_code"));
    assertEquals(List.of("http"), values(summary, "calls", "tenavu.connector"));
  }

  @Test
  @DisplayName("Recording fails")
  void recordingFails() {
    starts.start("e", sink);
    starts.stage("e", "received", sink);
    Result<Object, Object> broken = result(new AtomicInteger(), new IllegalStateException("synthetic secret"));
    Ending ending = new Ending();
    List<String> lines = new ArrayList<>();
    disabled(OutboundCall.Calls.of(starts, "e", sink), lines).run(returning(broken), ending);
    assertSame(broken, ending.result);
    assertEquals(1, warnings.size(), warnings.toString());
    assertTrue(warnings.get(0).startsWith("summary|failed|"), warnings.get(0));
    assertTrue(warnings.get(0).contains("java.lang.IllegalStateException"), warnings.get(0));
    assertFalse(warnings.get(0).contains("synthetic secret"), warnings.get(0));
    // The end is written, with its duration and without a summary.
    FlowStarts.Ended ended = starts.take("e");
    assertTrue(ended.durationMs() != null);
    assertNull(ended.carries() ? Summary.of(ended.summary(), null, path -> null) : null);
    Trace trace = new Trace("server.end");
    trace.duration = ended.durationMs();
    assertTrue(trace.run().has("tenavu.duration_ms"));
  }

  @Test
  @DisplayName("Recording fails: a summary that cannot be masked is left out of the event only")
  void unmaskableSummary() {
    LogEvent.Context context = new LogEvent.Context("orders-api", null, "test", "c-1", "orders-flow", false);
    Map<String, Object> recorded = new LinkedHashMap<>();
    // A value the masking cannot walk: a key that is not a string.
    recorded.put("calls", List.of(Map.of(1, "x")));
    String line = new LogEvent(POLICY, sink).line(context, Severity.INFO,
        new LogEvent.Fields("end", null, "server.end", null, null, null, null, null).with(recorded), Instant.now());
    assertFalse(EventSchema.valid(line).has("tenavu.summary"), line);
    assertEquals("end", EventSchema.valid(line).get("body").asText());
    assertFalse(EventSchema.valid(line).has("tenavu.masked_fields"), line);
  }

  @Test
  @DisplayName("Off")
  void off() {
    Settings off = Settings.of(name -> Optional.of("false").filter(v -> name.equals(Settings.SUMMARY)));
    Settings on = Settings.of(name -> Optional.empty());
    assertFalse(off.summary());
    assertTrue(on.summary());

    // The scope: with no summary, a disabled call reads nothing; with one, it reads its status.
    starts.start("e", sink);
    AtomicInteger reads = new AtomicInteger();
    disabled(OutboundCall.Calls.NONE, new ArrayList<>()).run(returning(result(reads, null)), new Ending());
    assertEquals(0, reads.get());
    assertEquals(0, starts.held());
    disabled(OutboundCall.Calls.of(starts, "e", sink), new ArrayList<>())
        .run(returning(result(reads, null)), new Ending());
    assertTrue(reads.get() > 0);
    assertEquals(1, starts.held());
    starts.take("e");

    // The automatic call events, through to the call's end.
    assertEquals(0, heldAfterAnAutomaticCall(off, "off"));
    assertEquals(1, heldAfterAnAutomaticCall(on, "on"));
  }

  /** The entries held once a db:select has run between its automatic events, with the setting. */
  private int heldAfterAnAutomaticCall(Settings settings, String eventId) {
    starts.start(eventId, sink);
    Shared.Loaded loaded = new Shared.Loaded(POLICY, settings, "orders", null, "test", false);
    AutomaticCalls calls = new AutomaticCalls(loaded, java.util.Set.of("db"), name -> Optional.empty(), List::of,
        location -> Map.of(), new BusinessKeys(), new Categories(name -> new RecordingLogger(false)), starts);
    InterceptionEvent event = proxy(InterceptionEvent.class,
        Map.of("getContext", proxy(EventContext.class, Map.of("getId", eventId)),
            "getCorrelationId", "c", "getMessage", Fakes.message("p", "a")));
    CompletableFuture<InterceptionEvent> pending = new CompletableFuture<>();
    CompletableFuture<InterceptionEvent> passed = calls.around(Fakes.operation("f/processors/0", "db", "select"),
        Map.of(), event, proxy(InterceptionAction.class, Map.of("proceed", pending)));
    pending.complete(event);
    assertSame(event, passed.join());
    int held = starts.held();
    starts.take(eventId);
    return held;
  }

  @Test
  void nothingIsKeptWhenOff() {
    starts.summaries(false);
    starts.start("uuid", sink);
    starts.start("uuid_1", sink);
    starts.stage("uuid_1", "received", sink);
    starts.call("uuid_1", call(1, null), sink);
    assertFalse(starts.recording("uuid"));
    starts.lose("uuid");
    assertEquals(0, starts.held());
    FlowStarts.Ended child = starts.take("uuid_1");
    assertTrue(child.durationMs() != null);
    assertFalse(child.carries());
    assertTrue(starts.take("uuid").durationMs() != null);
    // Nor is a start the full map drops remembered.
    for (int i = 0; i <= FlowStarts.LIMIT; i++) {
      starts.start("other-" + i, sink);
    }
    assertEquals(0, starts.done());
  }

  private static final java.util.function.Function<String, TracePointFields.Place> PLACES =
      path -> new TracePointFields.Place("orders.xml", 7, path);

  private static org.mule.runtime.api.message.Error failure(String type) {
    return Errors.of("HTTP", type, "GET https://x.example/?token=abcdef123456 failed",
        "orders/processors/0 @ app:orders.xml:7", null);
  }

  /** What an "error" event records, as the operation does it. */
  private void logged(String eventId, org.mule.runtime.api.message.Error error) {
    starts.error(eventId, Summary.describe(error, PLACES), sink);
  }

  private Map<String, Object> summaryOf(String eventId, Object given) {
    return Summary.of(starts.take(eventId).summary(), given, PLACES);
  }

  private static void assertError(Map<String, Object> summary, String type) {
    Map<?, ?> error = (Map<?, ?>) summary.get("error");
    assertEquals(type, error.get("error.type"));
    assertEquals("orders.xml", error.get("code.file.path"));
    assertEquals(7, error.get("code.line.number"));
  }

  @Test
  @DisplayName("Failed expression")
  void failedExpression() {
    starts.start("e", sink);
    assertError(summaryOf("e", failure("BAD_REQUEST")), "HTTP:BAD_REQUEST");
  }

  @Test
  @DisplayName("Failed call")
  void failedCall() {
    starts.start("e", sink);
    starts.call("e", call(1, "HTTP:TIMEOUT"), sink);
    Map<String, Object> summary = summaryOf("e", failure("TIMEOUT"));
    assertEquals(List.of("HTTP:TIMEOUT"), values(summary, "calls", "error.type"));
    assertError(summary, "HTTP:TIMEOUT");
  }

  @Test
  @DisplayName("No message")
  void noMessage() {
    starts.start("e", sink);
    logged("e", failure("TIMEOUT"));
    Map<String, Object> summary = summaryOf("e", null);
    assertError(summary, "HTTP:TIMEOUT");
    assertFalse(summary.toString().contains("token"), summary.toString());
  }

  @Test
  @DisplayName("Handled error")
  void handledError() {
    starts.start("e", sink);
    starts.call("e", call(1, "HTTP:TIMEOUT"), sink);
    Map<String, Object> summary = summaryOf("e", null);
    assertEquals(List.of("HTTP:TIMEOUT"), values(summary, "calls", "error.type"));
    assertFalse(summary.containsKey("error"));
  }

  @Test
  @DisplayName("Handled and logged")
  void handledAndLogged() {
    starts.start("e", sink);
    logged("e", failure("NOT_FOUND"));
    // The last one wins, a referenced flow's included.
    logged("e_3", failure("TIMEOUT"));
    assertError(summaryOf("e", null), "HTTP:TIMEOUT");
    assertEquals(0, starts.held());
  }

  @Test
  @DisplayName("Hand-written end after the handler")
  void handWrittenEndAfterTheHandler() {
    starts.start("e", sink);
    logged("e", failure("TIMEOUT"));
    // An error event with no error records nothing: the operation does not call.
    assertError(summaryOf("e", null), "HTTP:TIMEOUT");
  }

  @Test
  @DisplayName("Hand-written end in a handler")
  void handWrittenEndInAHandler() {
    starts.start("e", sink);
    logged("e", failure("NOT_FOUND"));
    assertError(summaryOf("e", failure("TIMEOUT")), "HTTP:TIMEOUT");
  }
}
