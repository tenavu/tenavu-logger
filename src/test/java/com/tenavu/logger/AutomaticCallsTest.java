/*
 * What a flow cannot set up for the automatic call events: a message that cannot be read, an
 * operation that completes with neither a result nor an error, a log that fails. The interceptor's
 * arguments are fakes; OutboundCall, the policy and the event builder are real. The applications of
 * tenavu/tenavu-tests, src/it/tenavu-logger, prove the rest in a runtime.
 */
package com.tenavu.logger;

import static com.tenavu.logger.Fakes.proxy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import com.tenavu.logger.internal.policy.CapturingLogs;
import com.tenavu.logger.internal.policy.DataPolicy;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.event.EventContext;
import org.mule.runtime.api.interception.InterceptionAction;
import org.mule.runtime.api.interception.InterceptionEvent;
import org.mule.runtime.api.interception.ProcessorParameterValue;
import org.mule.runtime.api.message.Message;
import org.mule.runtime.api.metadata.DataType;
import org.mule.runtime.api.metadata.TypedValue;

class AutomaticCallsTest {

  private static final DataPolicy POLICY =
      DataPolicy.load(new URLClassLoader(new URL[0], null), name -> Optional.empty());

  private final RecordingLogger logger = new RecordingLogger(false);
  /** The parameters the configuration has for the operation. */
  private final Map<String, String> sent = new HashMap<>(Map.of("body", "#[payload]", "content", "#[payload]"));
  private final AutomaticCalls calls = new AutomaticCalls(
      new Shared.Loaded(POLICY, Settings.of(name -> Optional.empty()), "orders", null, "test", false),
      Set.of("http", "vm"), name -> Optional.ofNullable(Map.of("tenavu.trace.peers.Pay", "payments-api").get(name)),
      List::of, location -> sent, new BusinessKeys(), new Categories(name -> logger), new FlowStarts(System::nanoTime));
  private final ComponentLocation request = Fakes.operation("f/processors/0", "http", "request");

  @BeforeEach
  void forgetTheLog() {
    CapturingLogs.messages().clear();
  }

  private static InterceptionEvent event(String id, Object message) {
    return proxy(InterceptionEvent.class, Map.of("getContext", proxy(EventContext.class, Map.of("getId", id)),
        "getCorrelationId", "c-" + id, "getMessage", message));
  }

  private static InterceptionAction action(CompletableFuture<InterceptionEvent> result) {
    return proxy(InterceptionAction.class, Map.of("proceed", result));
  }

  private static Map<String, ProcessorParameterValue> parameters(String name, String value) {
    return Map.of(name, proxy(ProcessorParameterValue.class, Map.of("providedValue", value)));
  }

  private JsonNode line(int index) {
    return EventSchema.valid(logger.messages.get(index));
  }

  @Test
  @DisplayName("Writing fails")
  void writingFails() {
    InterceptionEvent unreadable = event("a", new IllegalStateException("synthetic secret"));
    CompletableFuture<InterceptionEvent> result = CompletableFuture.completedFuture(unreadable);
    // The call goes on and gives what it would give.
    assertSame(result, calls.around(request, Map.of(), unreadable, action(result)));
    assertEquals(List.of(), logger.messages);
    assertTrue(CapturingLogs.messages().toString().contains("could not be written (java.lang.IllegalStateException)"));
    assertFalse(CapturingLogs.messages().toString().contains("synthetic secret"));
    // The result cannot be read after the call: the same event goes on, with a warning.
    InterceptionEvent after = event("b", new IllegalStateException("synthetic secret"));
    InterceptionEvent before = event("b", Fakes.message("p", null));
    assertSame(after, calls.around(request, Map.of(), before, action(CompletableFuture.completedFuture(after))).join());
    assertEquals(1, logger.messages.size(), "only client.start");
    // A failed call whose log fails still fails with its own error.
    logger.failing = true;
    CompletableFuture<InterceptionEvent> failing = new CompletableFuture<>();
    CompletableFuture<InterceptionEvent> passed = calls.around(request, Map.of(), before, action(failing));
    IllegalStateException own = new IllegalStateException("the call's own");
    failing.completeExceptionally(own);
    // As it is, not wrapped: wrapped, the runtime loses the response of a MULE:UNKNOWN (an HTTP 409).
    assertSame(own, passed.handle((value, error) -> error).join());
  }

  @Test
  @DisplayName("Call fails: a result without one, with no error either, is a failure")
  void neitherResultNorError() {
    InterceptionEvent before = event("a", Fakes.message("p", null));
    calls.around(request, parameters("config-ref", "Pay"), before, action(CompletableFuture.completedFuture(null)));
    assertEquals("client.end", line(1).get("tenavu.trace_point").asText());
    assertEquals("ERROR", line(1).get("severity_text").asText());
    assertEquals("Request failed", line(1).get("body").asText());
    assertEquals("payments-api", line(1).get("server.service.name").asText());
  }

  @Test
  @DisplayName("Target: the status is the one the connector notifies, and nothing is left waiting")
  void targeted() {
    InterceptionEvent before = event("a", Fakes.message("p", new Attributes.Response(999)));
    CompletableFuture<InterceptionEvent> pending = new CompletableFuture<>();
    calls.around(request, parameters("target", "answer"), before, action(pending));
    assertEquals(1, calls.waiting());
    calls.response("other", "f/processors/0", new Attributes.Response(500));
    calls.response("a", "f/processors/0", new Attributes.Response(201));
    pending.complete(before);
    assertEquals(201, line(1).get("http.response.status_code").asInt());
    assertEquals(0, calls.waiting());
  }

  /** The fallback timers the calls under test scheduled, to run by hand. */
  private final List<Runnable> timers = new java.util.ArrayList<>();
  private final AutomaticCalls timed = new AutomaticCalls(
      new Shared.Loaded(POLICY, Settings.of(name -> Optional.empty()), "orders", null, "test", false),
      Set.of("http", "vm"), name -> Optional.empty(), List::of, location -> sent, location -> sent,
      new BusinessKeys(), new Categories(name -> logger), new FlowStarts(System::nanoTime), DebugSession.NONE,
      timers::add);

  @Test
  @DisplayName("Target (automatic-events): completion before the notification, the end carries the status")
  void targetCompletesFirst() {
    InterceptionEvent before = event("a", Fakes.message("p", new Attributes.Response(999)));
    CompletableFuture<InterceptionEvent> pending = new CompletableFuture<>();
    timed.around(request, parameters("target", "answer"), before, action(pending));
    pending.complete(before);
    // Nothing is written until the status comes, and the call is still waited for.
    assertEquals(1, logger.messages.size(), "only client.start");
    assertEquals(1, timed.waiting());
    timed.response("a", "f/processors/0", new Attributes.Response(201));
    assertEquals(2, logger.messages.size());
    assertEquals("client.end", line(1).get("tenavu.trace_point").asText());
    assertEquals(201, line(1).get("http.response.status_code").asInt());
    assertEquals(0, timed.waiting());
    // A second notification and the fallback write nothing more.
    timed.response("a", "f/processors/0", new Attributes.Response(500));
    timers.forEach(Runnable::run);
    assertEquals(2, logger.messages.size());
  }

  @Test
  @DisplayName("Target (automatic-events): notification before completion, nothing waits")
  void targetNotifiedFirst() {
    InterceptionEvent before = event("a", Fakes.message("p", new Attributes.Response(999)));
    CompletableFuture<InterceptionEvent> pending = new CompletableFuture<>();
    timed.around(request, parameters("target", "answer"), before, action(pending));
    timed.response("a", "f/processors/0", new Attributes.Response(201));
    assertEquals(1, logger.messages.size());
    pending.complete(before);
    assertEquals(2, logger.messages.size());
    assertEquals(201, line(1).get("http.response.status_code").asInt());
    assertEquals(0, timed.waiting());
    assertEquals(List.of(), timers, "no fallback needed");
  }

  @Test
  @DisplayName("Target (automatic-events): no notification, the end is written after the fallback without status")
  void targetNeverNotified() {
    InterceptionEvent before = event("a", Fakes.message("p", new Attributes.Response(999)));
    CompletableFuture<InterceptionEvent> pending = new CompletableFuture<>();
    timed.around(request, parameters("target", "answer"), before, action(pending));
    pending.complete(before);
    assertEquals(1, logger.messages.size());
    assertEquals(1, timers.size());
    timers.get(0).run();
    assertEquals(2, logger.messages.size());
    assertEquals("client.end", line(1).get("tenavu.trace_point").asText());
    assertFalse(line(1).has("http.response.status_code"));
    assertEquals(0, timed.waiting());
    // A notification that comes too late writes nothing.
    timed.response("a", "f/processors/0", new Attributes.Response(201));
    assertEquals(2, logger.messages.size());
  }

  @Test
  @DisplayName("Target (automatic-events): a failed targeted call writes at once and waits for nothing")
  void targetFailed() {
    InterceptionEvent before = event("a", Fakes.message("p", new Attributes.Response(999)));
    CompletableFuture<InterceptionEvent> failing = new CompletableFuture<>();
    timed.around(request, parameters("target", "answer"), before, action(failing));
    failing.completeExceptionally(new IllegalStateException("synthetic"));
    assertEquals(2, logger.messages.size());
    assertEquals("ERROR", line(1).get("severity_text").asText());
    assertEquals(0, timed.waiting());
    assertEquals(List.of(), timers);
  }

  private AutomaticCalls timedWith(FlowStarts starts, java.util.function.Consumer<Runnable> later) {
    return new AutomaticCalls(
        new Shared.Loaded(POLICY, Settings.of(name -> Optional.empty()), "orders", null, "test", false),
        Set.of("http", "vm"), name -> Optional.empty(), List::of, location -> sent, location -> sent,
        new BusinessKeys(), new Categories(name -> logger), starts, DebugSession.NONE, later);
  }

  @Test
  @DisplayName("Target (automatic-events): one place twice under one event, each end has its own status")
  void targetSamePlaceTwice() {
    InterceptionEvent before = event("a", Fakes.message("p", new Attributes.Response(999)));
    CompletableFuture<InterceptionEvent> first = new CompletableFuture<>();
    CompletableFuture<InterceptionEvent> second = new CompletableFuture<>();
    timed.around(request, parameters("target", "answer"), before, action(first));
    first.complete(before);
    timed.around(request, parameters("target", "answer"), before, action(second));
    assertEquals(2, timed.waiting());
    timed.response("a", "f/processors/0", new Attributes.Response(201));
    assertEquals(3, logger.messages.size(), "the first call's end");
    assertEquals(201, line(2).get("http.response.status_code").asInt());
    assertEquals(1, timed.waiting());
    timed.response("a", "f/processors/0", new Attributes.Response(404));
    second.complete(before);
    assertEquals(4, logger.messages.size());
    assertEquals(404, line(3).get("http.response.status_code").asInt());
    assertEquals(0, timed.waiting());
  }

  @Test
  @DisplayName("Target (automatic-events): the fallback of the first call leaves the second one's entry")
  void targetFallbackKeepsTheNewerCall() {
    InterceptionEvent before = event("a", Fakes.message("p", new Attributes.Response(999)));
    CompletableFuture<InterceptionEvent> first = new CompletableFuture<>();
    CompletableFuture<InterceptionEvent> second = new CompletableFuture<>();
    timed.around(request, parameters("target", "answer"), before, action(first));
    first.complete(before);
    timed.around(request, parameters("target", "answer"), before, action(second));
    timers.get(0).run();
    assertEquals(3, logger.messages.size());
    assertFalse(line(2).has("http.response.status_code"));
    assertEquals(1, timed.waiting(), "the second call is still waited for");
    timed.response("a", "f/processors/0", new Attributes.Response(202));
    second.complete(before);
    assertEquals(202, line(3).get("http.response.status_code").asInt());
    assertEquals(0, timed.waiting());
  }

  @Test
  @DisplayName("Target (automatic-events): a timer that cannot be scheduled writes the end at once, without status")
  void targetNoTimer() {
    AutomaticCalls broken = timedWith(new FlowStarts(System::nanoTime), task -> {
      throw new java.util.concurrent.RejectedExecutionException("synthetic");
    });
    InterceptionEvent before = event("a", Fakes.message("p", new Attributes.Response(999)));
    CompletableFuture<InterceptionEvent> pending = new CompletableFuture<>();
    broken.around(request, parameters("target", "answer"), before, action(pending));
    pending.complete(before);
    assertEquals(2, logger.messages.size());
    assertFalse(line(1).has("http.response.status_code"));
    assertEquals(0, broken.waiting());
  }

  @Test
  @DisplayName("Target (automatic-events): a log that fails in the late end is contained and nothing stays waiting")
  void targetLateEndFails() {
    InterceptionEvent before = event("a", Fakes.message("p", new Attributes.Response(999)));
    CompletableFuture<InterceptionEvent> pending = new CompletableFuture<>();
    timed.around(request, parameters("target", "answer"), before, action(pending));
    pending.complete(before);
    logger.failing = true;
    timed.response("a", "f/processors/0", new Attributes.Response(201));
    assertEquals(0, timed.waiting());
    int attempted = logger.messages.size();
    timers.forEach(Runnable::run);
    assertEquals(attempted, logger.messages.size(), "the fallback finds nothing to write");
  }

  @Test
  @DisplayName("Target (automatic-events): a waiting status the bounded map dropped is written by the fallback once")
  void targetEvicted() {
    InterceptionEvent before = event("first", Fakes.message("p", new Attributes.Response(999)));
    CompletableFuture<InterceptionEvent> pending = new CompletableFuture<>();
    timed.around(request, parameters("target", "answer"), before, action(pending));
    pending.complete(before);
    for (int i = 0; i < AutomaticCalls.LIMIT; i++) {
      InterceptionEvent other = event("o" + i, Fakes.message("p", null));
      timed.around(request, parameters("target", "answer"), other, action(new CompletableFuture<>()));
    }
    int written = logger.messages.size();
    timed.response("first", "f/processors/0", new Attributes.Response(201));
    assertEquals(written, logger.messages.size(), "its entry is gone: the notification finds nothing");
    timers.get(0).run();
    assertEquals(written + 1, logger.messages.size());
    assertFalse(logger.messages.get(written).contains("http.response.status_code"));
    timers.get(0).run();
    assertEquals(written + 1, logger.messages.size(), "once");
    // A call that completes after its entry was dropped is written at once.
    InterceptionEvent late = event("o0", Fakes.message("p", new Attributes.Response(999)));
    CompletableFuture<InterceptionEvent> done = new CompletableFuture<>();
    int before2 = logger.messages.size();
    timed.around(request, parameters("target", "answer"), late, action(done));
    for (int i = 0; i < AutomaticCalls.LIMIT; i++) {
      timed.around(request, parameters("target", "answer"), event("p" + i, Fakes.message("p", null)),
          action(new CompletableFuture<>()));
    }
    int mid = logger.messages.size();
    done.complete(late);
    assertEquals(mid + 1, logger.messages.size());
    assertTrue(before2 < mid);
  }

  @Test
  @DisplayName("Target (automatic-events): the call is in the summary once, at completion, without status")
  void targetSummary() {
    FlowStarts starts = new FlowStarts(System::nanoTime);
    AutomaticCalls summed = timedWith(starts, timers::add);
    Warnings none = (field, rule, message) -> { };
    starts.start("a", none);
    InterceptionEvent before = event("a", Fakes.message("p", new Attributes.Response(999)));
    CompletableFuture<InterceptionEvent> pending = new CompletableFuture<>();
    summed.around(request, parameters("target", "answer"), before, action(pending));
    pending.complete(before);
    // The flow ends before the notification: its summary already has the call.
    FlowStarts.Ended ended = starts.take("a");
    Map<String, Object> summary = Summary.of(ended.summary(), null, path -> null);
    List<?> recorded = (List<?>) summary.get("calls");
    assertEquals(1, recorded.size());
    assertFalse(((Map<?, ?>) recorded.get(0)).containsKey("http.response.status_code"));
    summed.response("a", "f/processors/0", new Attributes.Response(201));
    assertEquals(201, line(1).get("http.response.status_code").asInt());
    assertEquals(0, summed.waiting());
    assertNull(starts.take("a").summary(), "nothing was recorded again");
  }

  @Test
  @DisplayName("Inside the scope: the ids a log-request's processors run under, and their children")
  void insideTheScope() {
    calls.scope("flow_7");
    for (String id : List.of("flow_7", "flow_7_3", "flow_7_3_9")) {
      InterceptionEvent inside = event(id, Fakes.message("p", null));
      calls.around(request, Map.of(), inside, action(CompletableFuture.completedFuture(inside)));
    }
    assertEquals(List.of(), logger.messages);
    InterceptionEvent beside = event("flow_8", Fakes.message("p", null));
    calls.around(request, Map.of(), beside, action(CompletableFuture.completedFuture(beside)));
    assertEquals(2, logger.messages.size());
    calls.scopeEnded("flow");
    InterceptionEvent after = event("flow_7", Fakes.message("p", null));
    calls.around(request, Map.of(), after, action(CompletableFuture.completedFuture(after)));
    assertEquals(4, logger.messages.size(), "a scope that ended is forgotten");
  }

  @Test
  @DisplayName("Inside the scope: a running log-request is not forgotten under load")
  void aRunningScopeUnderLoad() {
    calls.scope("slow_1");
    for (int i = 0; i <= AutomaticCalls.LIMIT; i++) {
      calls.scope("f" + i + "_1");
      calls.scopeEnded("f" + i);
    }
    InterceptionEvent inside = event("slow_1", Fakes.message("p", null));
    calls.around(request, Map.of(), inside, action(CompletableFuture.completedFuture(inside)));
    assertEquals(List.of(), logger.messages);
    assertEquals(List.of(), CapturingLogs.messages().stream().filter(message -> message.contains("running")).toList());
    // More running at once than the bound: the eldest is dropped, and one warning says so.
    for (int i = 0; i <= AutomaticCalls.LIMIT; i++) {
      calls.scope("g" + i + "_1");
    }
    assertEquals(1, CapturingLogs.messages().stream().filter(message -> message.contains("are running")).count());
  }

  @Test
  @DisplayName("What a traced call never carries: the size and media type are of what is sent only")
  void sizeAndMediaTypeOfWhatIsSent() {
    record Case(String connector, String operation, String body, boolean carried) {
    }
    int path = 0;
    for (Case one : List.of(new Case("http", "request", "#[payload]", true),
        new Case("http", "request", "#[vars.other]", false), new Case("db", "insert", "#[payload]", false),
        new Case("db", "select", "#[payload]", false), new Case("file", "read", "#[payload]", false),
        new Case("file", "list", "#[payload]", false), new Case("vm", "consume", "#[payload]", false),
        new Case("file", "write", "#[payload]", true), new Case("file", "write", "#['x']", false))) {
      logger.messages.clear();
      sent.put("body", one.body());
      sent.put("content", one.body());
      AutomaticCalls all = new AutomaticCalls(
          new Shared.Loaded(POLICY, Settings.of(name -> Optional.empty()), "orders", null, "test", false),
          Set.of("http", "db", "file", "vm"), name -> Optional.empty(), List::of, location -> sent,
          new BusinessKeys(), new Categories(name -> logger), new FlowStarts(System::nanoTime));
      InterceptionEvent before = event("s", proxy(Message.class, Map.of(
          "getPayload", new TypedValue<>("sent", DataType.TEXT_STRING), "getAttributes", TypedValue.of(null))));
      all.around(Fakes.operation("f/processors/" + path++, one.connector(), one.operation()), Map.of(), before,
          action(new CompletableFuture<>()));
      assertEquals(one.carried(), line(0).has("tenavu.media_type"), one.toString());
      if (!one.carried()) {
        assertFalse(line(0).has("http.request.body.size"), one.toString());
      }
    }
  }

  @Test
  @DisplayName("Writing fails: also when the warning itself cannot be written")
  void theWarningFails() {
    InterceptionEvent unreadable = event("a", new IllegalStateException("synthetic secret"));
    CompletableFuture<InterceptionEvent> result = CompletableFuture.completedFuture(unreadable);
    CapturingLogs.failing(true);
    try {
      assertSame(result, calls.around(request, Map.of(), unreadable, action(result)));
      Shared.warn("tenavu-logger: {}", "anything");
    } finally {
      CapturingLogs.failing(false);
    }
  }

  /** A message whose payload counts how often it is asked for. */
  private static Message counting(AtomicInteger payloadReads) {
    return (Message) java.lang.reflect.Proxy.newProxyInstance(Message.class.getClassLoader(), new Class<?>[] {Message.class},
        (proxy, method, args) -> switch (method.getName()) {
          case "getPayload" -> {
            payloadReads.incrementAndGet();
            yield TypedValue.of("body");
          }
          case "getAttributes" -> TypedValue.of(null);
          default -> throw new UnsupportedOperationException(method.getName());
        });
  }

  /**
   * One call of a session that holds the correlation id c-a: how often the XML of the component was
   * asked what it writes, and how often the payload was asked for. The request is the event "a".
   */
  private int[] session(String correlationId, boolean debugEnabled) {
    java.time.Instant now = java.time.Instant.parse("2026-12-06T12:00:00Z");
    Map<String, String> properties = Map.of("tenavu.debug.correlation_ids", "c-a", "tenavu.debug.until",
        "2026-12-06T13:00:00Z", "tenavu.payload.enabled", "true");
    DebugSession debug = new DebugSession(() -> now, note -> { });
    Settings settings = Settings.of(name -> Optional.ofNullable(properties.get(name)), now);
    debug.configure(settings.debug(), new RecordingLogger(debugEnabled));
    AtomicInteger written = new AtomicInteger();
    AtomicInteger payloadReads = new AtomicInteger();
    AutomaticCalls matched = new AutomaticCalls(new Shared.Loaded(POLICY, settings, "orders", null, "test", true),
        Set.of("http"), name -> Optional.empty(), List::of, location -> sent, location -> {
          written.incrementAndGet();
          return sent;
        }, new BusinessKeys(), new Categories(name -> logger), new FlowStarts(System::nanoTime), debug);
    InterceptionEvent before = proxy(InterceptionEvent.class, Map.of("getContext",
        proxy(EventContext.class, Map.of("getId", "a")), "getCorrelationId", correlationId, "getMessage",
        counting(payloadReads)));
    matched.around(request, Map.of(), before, action(CompletableFuture.completedFuture(before)));
    return new int[] {written.get(), payloadReads.get()};
  }

  @Test
  @DisplayName("Nothing is read before the gate and the ticket: a request that matches nothing, or a category below DEBUG, reads neither the XML nor the payload")
  void readsOnlyAfterTheTicket() {
    int[] other = session("c-other", true);
    int[] below = session("c-a", false);
    int[] matched = session("c-a", true);
    assertEquals(0, other[0]);
    assertEquals(0, below[0]);
    assertEquals(1, matched[0]);
    // The payload is asked for to know its size and media type whatever happens; the extra line asks once more.
    assertEquals(other[1], below[1]);
    assertTrue(matched[1] > other[1], "the matched request's extra line reads the payload");
  }
}
