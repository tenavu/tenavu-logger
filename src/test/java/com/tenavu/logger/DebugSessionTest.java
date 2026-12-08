/*
 * The debug session without a runtime (openspec change add-debug-session): its properties and
 * limits, the gate, the match and the cap, with a clock that is passed in and loggers that say
 * whether DEBUG is enabled. The automatic flow events are real, fed fake notifications; the
 * counts, the map of marks and the event builder are real. Each test is named after a scenario of
 * the debug-session spec; the application debug-session of
 * tenavu/tenavu-tests, src/it/tenavu-logger, proves the rest in a runtime.
 */
package com.tenavu.logger;

import static com.tenavu.logger.Fakes.proxy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import com.tenavu.logger.internal.policy.CapturingLogs;
import com.tenavu.logger.internal.policy.DataPolicy;

import java.net.URL;
import java.net.URLClassLoader;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.runtime.api.event.Event;
import org.mule.runtime.api.event.EventContext;
import org.mule.runtime.api.metadata.TypedValue;
import org.slf4j.event.Level;

class DebugSessionTest {

  private static final DataPolicy POLICY =
      DataPolicy.load(new URLClassLoader(new URL[0], null), name -> Optional.empty());
  private static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");
  private static final String UNTIL = "2026-12-06T13:00:00Z";
  private static final Warnings SINK = (field, rule, message) -> { };

  /** The attributes of an HTTP request. */
  public static final class Request {
    private final Map<String, String> headers;

    Request(Map<String, String> headers) {
      this.headers = headers;
    }

    Request(String key) {
      this(Map.of("x-tenavu-business-key", key, "client_id", "client-1"));
    }

    public String getMethod() {
      return "POST";
    }

    public String getListenerPath() {
      return "/orders";
    }

    public Map<String, String> getHeaders() {
      return headers;
    }
  }

  /** Attributes whose headers cannot be read. */
  public static final class Unreadable {
    public String getMethod() {
      return "POST";
    }

    public Map<String, String> getHeaders() {
      throw new IllegalStateException("synthetic header failure");
    }
  }

  /** The events of the application, but for the debug category. */
  private final RecordingLogger logger = new RecordingLogger(false);
  private RecordingLogger debugLogger = new RecordingLogger(true);
  private final RecordingLogger quiet = new RecordingLogger(false);

  {
    quiet.info = false;
  }
  private final AtomicReference<Instant> clock = new AtomicReference<>(NOW);
  private final List<String> notes = new ArrayList<>();
  private final DebugSession session = new DebugSession(clock::get, notes::add);
  private final BusinessKeys keys = new BusinessKeys();
  private final FlowStarts starts = new FlowStarts(System::nanoTime);
  private final Executions executions = new Executions(Executions.LIMIT);
  private boolean serverQuiet;

  @BeforeEach
  void forgetTheLog() {
    CapturingLogs.messages().clear();
  }

  private static Map<String, String> properties(String... pairs) {
    Map<String, String> map = new HashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      map.put(pairs[i], pairs[i + 1]);
    }
    return map;
  }

  private static Settings settings(Map<String, String> properties) {
    return Settings.of(name -> Optional.ofNullable(properties.get(name)), NOW);
  }

  /** Deploys with these properties: the session is set, and the flows are built over it. */
  private AutomaticFlows deploy(Map<String, String> properties, FlowModel model) {
    Settings settings = settings(properties);
    session.configure(settings.debug(), debugLogger);
    Shared.Loaded loaded = new Shared.Loaded(POLICY, settings, "orders", null, "test", true);
    Categories categories = new Categories(name -> name.equals("tenavu.logger.debug") ? debugLogger
        : serverQuiet && name.equals("tenavu.logger.server") ? quiet : logger);
    return new AutomaticFlows(loaded, Set.of(), () -> model, executions, starts, keys, categories, path -> null,
        session);
  }

  private AutomaticFlows deploy(Map<String, String> properties) {
    return deploy(properties, nothingByHand());
  }

  private static FlowModel nothingByHand() {
    return FlowModel.of(Set.of("orders"), List.of(), null);
  }

  private static FlowModel holding() {
    return FlowModel.of(Set.of("orders"),
        List.of(new FlowModel.Node("orders", "tenavu-logger", "log", Map.of("tracePoint", "server.start"), null)),
        null);
  }

  private static Event event(String id, String namespace, String name, Object attributes) {
    EventContext context = proxy(EventContext.class,
        Map.of("getId", id, "getOriginatingLocation", Fakes.source("orders", namespace, name)));
    return proxy(Event.class, Map.of("getContext", context, "getCorrelationId", "c-" + id,
        "getMessage", Fakes.message("body", attributes), "getVariables", new HashMap<String, TypedValue<?>>()));
  }

  private static Event event(String id, Object attributes) {
    return event(id, "http", "listener", attributes);
  }

  /** One execution: its start and its end. */
  private void run(AutomaticFlows flows, Event event) {
    flows.started("orders", event);
    flows.ended("orders", event, false);
  }

  private static JsonNode line(RecordingLogger from, int index) {
    return EventSchema.valid(from.messages.get(index));
  }

  private static Map<String, String> correlation(String... values) {
    return properties("tenavu.debug.correlation_ids", String.join(",", values), "tenavu.debug.until", UNTIL);
  }

  // Properties and limits

  @Test
  @DisplayName("Not set")
  void notSet() {
    AutomaticFlows flows = deploy(Map.of());
    assertFalse(session.active());
    assertFalse(session.open());
    assertSame(DebugSession.Probe.OFF, session.probe("c", "K", keys, "e"));
    run(flows, event("a", new Request("ORD-1")));
    assertEquals(2, logger.messages.size());
    assertEquals(List.of(), debugLogger.messages);
    assertEquals(List.of(), notes);
    assertEquals(0, keys.size());
  }

  @Test
  @DisplayName("Until alone")
  void untilAlone() {
    Settings alone = settings(properties("tenavu.debug.until", UNTIL));
    assertFalse(alone.debug().on());
    assertFalse(alone.debug().past());
    deploy(properties("tenavu.debug.until", UNTIL));
    assertFalse(session.active());
    assertEquals(List.of(), notes);
  }

  @Test
  @DisplayName("Missing expiry")
  void missingExpiry() {
    for (Map<String, String> bad : List.of(properties("tenavu.debug.business_keys", "SECRET-KEY"),
        properties("tenavu.debug.client_ids", "SECRET-KEY", "tenavu.debug.until", "  "))) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> settings(bad));
      assertTrue(e.getMessage().contains("tenavu.debug.until"), e.getMessage());
      assertFalse(e.getMessage().contains("SECRET-KEY"));
    }
  }

  @Test
  @DisplayName("Too far")
  void tooFar() {
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> settings(
        properties("tenavu.debug.correlation_ids", "SECRET-KEY", "tenavu.debug.until", "2026-12-07T13:00:00Z")));
    assertTrue(e.getMessage().contains("tenavu.debug.until"));
    assertFalse(e.getMessage().contains("SECRET-KEY"));
    // Exactly 24 hours is allowed; an end alone is checked as well.
    assertTrue(settings(properties("tenavu.debug.correlation_ids", "x", "tenavu.debug.until", "2026-12-07T12:00:00Z"))
        .debug().on());
    assertThrows(IllegalArgumentException.class,
        () -> settings(properties("tenavu.debug.until", "2026-12-07T13:00:00Z")));
  }

  @Test
  @DisplayName("Past expiry")
  void pastExpiry() {
    AutomaticFlows flows = deploy(properties("tenavu.debug.correlation_ids", "c-a", "tenavu.debug.until",
        "2026-12-06T11:00:00Z"));
    assertEquals(1, notes.size(), notes.toString());
    assertTrue(notes.get(0).contains("tenavu.debug.until has passed"));
    assertFalse(session.active());
    run(flows, event("a", new Request("ORD-1")));
    assertEquals(2, logger.messages.size());
    assertEquals(List.of(), debugLogger.messages);
  }

  @Test
  @DisplayName("Too many values")
  void tooManyValues() {
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> settings(properties(
        "tenavu.debug.client_ids", "c0,c1,c2,c3", "tenavu.debug.business_keys", "b0,b1,b2,b3",
        "tenavu.debug.correlation_ids", "r0,r1,r2", "tenavu.debug.until", UNTIL)));
    assertTrue(e.getMessage().contains("tenavu.debug.client_ids"));
    assertFalse(e.getMessage().contains("c0"));
    assertEquals(10, settings(properties("tenavu.debug.client_ids", "c0,c1,c2,c3",
        "tenavu.debug.business_keys", "b0,b1,b2", "tenavu.debug.correlation_ids", "r0,r1,r2",
        "tenavu.debug.until", UNTIL)).debug().count());
  }

  @Test
  @DisplayName("Expires while running")
  void expiresWhileRunning() {
    AutomaticFlows flows = deploy(correlation("c-a", "c-b"));
    run(flows, event("a", new Request("ORD-1")));
    assertEquals(2, debugLogger.messages.size());
    clock.set(Instant.parse("2026-12-06T13:00:00Z"));
    run(flows, event("b", new Request("ORD-2")));
    assertEquals(2, debugLogger.messages.size());
    assertEquals(4, logger.messages.size());
    assertEquals(1, notes.size(), "no warning when it ends: " + notes);
  }

  @Test
  @DisplayName("Values never in a warning")
  void valuesNeverInAWarning() {
    debugLogger = new RecordingLogger(false);
    Map<String, String> secrets = properties("tenavu.debug.client_ids", "SECRET-CLIENT",
        "tenavu.debug.business_keys", "SECRET-KEY", "tenavu.debug.correlation_ids", "SECRET-CORRELATION",
        "tenavu.debug.until", UNTIL);
    deploy(secrets);
    debugLogger.debug = true;
    session.preset("SECRET-KEY", DebugSession.CAP);
    session.preset("SECRET-CLIENT", DebugSession.CAP);
    DebugSession.Match match = session.match("SECRET-CORRELATION", "SECRET-KEY", marked("e", "SECRET-CLIENT"), "e");
    assertNotNull(session.ask(match));
    session.preset("SECRET-CORRELATION", DebugSession.CAP);
    assertNull(session.ask(match));
    new DebugSession(clock::get, notes::add).configure(settings(properties("tenavu.debug.business_keys",
        "SECRET-KEY", "tenavu.debug.until", "2026-12-06T11:00:00Z")).debug(), debugLogger);
    // One for the session, one for the category, one for each value at its cap, and the past end.
    assertEquals(6, notes.size(), notes.toString());
    assertTrue(notes.stream().noneMatch(note -> note.contains("SECRET")), notes.toString());
    assertTrue(notes.stream().anyMatch(note -> note.contains("tenavu.debug.business_keys")));
    assertTrue(notes.stream().anyMatch(note -> note.contains("does not have DEBUG enabled")));
  }

  private BusinessKeys marked(String eventId, String client) {
    BusinessKeys marks = new BusinessKeys();
    marks.mark(eventId, client, SINK);
    return marks;
  }

  // The category

  @Test
  @DisplayName("Category off")
  void categoryOff() {
    debugLogger = new RecordingLogger(false);
    AutomaticFlows flows = deploy(properties("tenavu.debug.client_ids", "client-1", "tenavu.debug.until", UNTIL));
    assertEquals(1, notes.stream().filter(note -> note.contains("does not have DEBUG enabled")).count());
    run(flows, event("a", new Request("ORD-1")));
    assertEquals(List.of(), debugLogger.messages);
    assertEquals(2, logger.messages.size());
    // Nothing was read for it: the request that started then is not marked, and nothing is counted.
    assertNull(keys.client("a"));
    assertEquals(0, session.lines("client-1"));
  }

  @Test
  @DisplayName("Category on")
  void categoryOn() {
    AutomaticFlows flows = deploy(correlation("c-a"));
    assertEquals(1, notes.size(), notes.toString());
    assertFalse(notes.stream().anyMatch(note -> note.contains("does not have DEBUG enabled")));
    run(flows, event("a", new Request("ORD-1")));
    assertEquals(2, debugLogger.messages.size());
    assertEquals(List.of(Level.DEBUG, Level.DEBUG), debugLogger.levels);
    JsonNode start = line(debugLogger, 0);
    assertEquals("DEBUG", start.get("severity_text").asText());
    assertEquals(5, start.get("severity_number").asInt());
    assertTrue(start.get("tenavu.debug_session").asBoolean());
    assertEquals(List.of(Level.INFO, Level.INFO), logger.levels);
    assertFalse(line(logger, 0).has("tenavu.debug_session"));
  }

  // Matching

  @Test
  @DisplayName("Correlation id")
  void correlationId() {
    AutomaticFlows flows = deploy(correlation("c-a"));
    run(flows, event("a", new Request("ORD-1")));
    assertEquals(2, debugLogger.messages.size());
    assertEquals("server.start", line(debugLogger, 0).get("tenavu.trace_point").asText());
    assertEquals("server.end", line(debugLogger, 1).get("tenavu.trace_point").asText());
    assertEquals("c-a", line(debugLogger, 1).get("tenavu.correlation_id").asText());
  }

  @Test
  @DisplayName("Business key")
  void businessKey() {
    AutomaticFlows flows = deploy(properties("tenavu.debug.business_keys", "ORD-1", "tenavu.debug.until", UNTIL));
    run(flows, event("a", new Request("ORD-1")));
    assertEquals(2, debugLogger.messages.size());
    assertEquals("ORD-1", line(debugLogger, 0).get("tenavu.business.key").asText());
    assertEquals("ORD-1", line(debugLogger, 1).get("tenavu.business.key").asText());
  }

  @Test
  @DisplayName("Client id")
  void clientId() {
    AutomaticFlows flows = deploy(properties("tenavu.debug.client_ids", "client-1", "tenavu.debug.until", UNTIL));
    run(flows, event("a", new Request("ORD-1")));
    assertEquals(2, debugLogger.messages.size());
    assertEquals("client-1", line(debugLogger, 0).get("tenavu.client.id").asText());
    assertEquals("server.end", line(debugLogger, 1).get("tenavu.trace_point").asText());
  }

  @Test
  @DisplayName("Client id below the level")
  void clientIdBelowTheLevel() {
    serverQuiet = true;
    AutomaticFlows flows = deploy(properties("tenavu.debug.client_ids", "client-1", "tenavu.debug.until", UNTIL));
    run(flows, event("a", new Request("ORD-1")));
    assertEquals(List.of(), quiet.messages);
    assertEquals(2, debugLogger.messages.size());
    assertEquals("server.end", line(debugLogger, 1).get("tenavu.trace_point").asText());
  }

  @Test
  @DisplayName("No start")
  void noStart() {
    AutomaticFlows flows = deploy(properties("tenavu.debug.client_ids", "client-1", "tenavu.debug.until", UNTIL));
    Event consumed = event("a", "jms", "listener", new Request("ORD-1"));
    run(flows, consumed);
    assertEquals(2, logger.messages.size());
    assertEquals("consumer.start", line(logger, 0).get("tenavu.trace_point").asText());
    assertEquals(List.of(), debugLogger.messages);
    assertNull(keys.client("a"));
  }

  @Test
  @DisplayName("Later match")
  void laterMatch() {
    deploy(properties("tenavu.debug.business_keys", "ORD-1", "tenavu.debug.until", UNTIL));
    assertNull(session.match("c", keys.find("e"), keys, "e"));
    assertNull(session.match("c", keys.find("e_1"), keys, "e_1"));
    keys.put("e", "ORD-1", SINK);
    assertEquals(List.of("business_key"), session.kindsOf(session.match("c", keys.find("e_2"), keys, "e_2")));
  }

  @Test
  @DisplayName("Other request")
  void otherRequest() {
    AutomaticFlows flows = deploy(properties("tenavu.debug.business_keys", "ORD-1", "tenavu.debug.client_ids",
        "other-client", "tenavu.debug.until", UNTIL));
    run(flows, event("a", new Request("ORD-2")));
    assertEquals(List.of(), debugLogger.messages);
    assertEquals(2, logger.messages.size());
    assertEquals(0, session.lines("ORD-1"));
  }

  @Test
  @DisplayName("Evicted")
  void evicted() {
    AutomaticFlows flows = deploy(properties("tenavu.debug.client_ids", "client-1", "tenavu.debug.until", UNTIL));
    Event event = event("a", new Request("ORD-1"));
    flows.started("orders", event);
    assertEquals("client-1", keys.client("a"));
    for (int i = 0; i < BusinessKeys.LIMIT + 1; i++) {
      keys.put("other" + i, "K" + i, SINK);
    }
    assertNull(keys.client("a"));
    flows.ended("orders", event, false);
    // The start had its line; the end, not matched any more, has none, and nothing failed.
    assertEquals(1, debugLogger.messages.size());
    assertEquals(2, logger.messages.size());
    assertEquals(List.of(), CapturingLogs.messages().stream().filter(message -> message.contains("could not")).toList());
  }

  @Test
  @DisplayName("Repeated client id")
  void repeatedClientId() {
    AutomaticFlows flows = deploy(properties("tenavu.debug.client_ids", "client-1", "tenavu.debug.until", UNTIL));
    run(flows, event("a", new Request(Map.of("client_id", "client-1", "Client_Id", "client-1"))));
    assertEquals(List.of(), debugLogger.messages);
    assertEquals(2, logger.messages.size());
    assertNull(keys.client("a"));
  }

  @Test
  @DisplayName("Reading fails")
  void readingFails() {
    AutomaticFlows flows = deploy(properties("tenavu.debug.client_ids", "client-1", "tenavu.debug.until", UNTIL));
    run(flows, event("a", new Unreadable()));
    assertEquals(2, logger.messages.size());
    assertEquals(List.of(), debugLogger.messages);
    assertEquals("Flow started", line(logger, 0).get("body").asText());
    assertFalse(CapturingLogs.messages().toString().contains("synthetic header failure"));
  }

  // The cap

  private void emitLine(String correlation) {
    DebugSession.Match match = session.match(correlation, null, keys, "e");
    DebugSession.Ticket ticket = match == null ? null : session.ask(match);
    if (ticket != null) {
      session.emit(ticket, new LogEvent.Built(Map.of(), "{}"), SINK);
    }
  }

  @Test
  @DisplayName("Line cap")
  void lineCap() {
    deploy(correlation("c-a"));
    notes.clear();
    for (int i = 0; i < DebugSession.CAP + 5; i++) {
      emitLine("c-a");
    }
    assertEquals(DebugSession.CAP, debugLogger.messages.size());
    assertEquals(DebugSession.CAP, session.lines("c-a"));
    assertEquals(1, notes.size(), notes.toString());
    assertTrue(notes.get(0).contains("tenavu.debug.correlation_ids"));
    assertFalse(notes.get(0).contains("c-a"));
  }

  @Test
  @DisplayName("Busy value")
  void busyValue() {
    deploy(correlation("c-a", "c-b"));
    session.preset("c-a", DebugSession.CAP);
    emitLine("c-a");
    emitLine("c-b");
    assertEquals(1, debugLogger.messages.size());
    assertEquals(DebugSession.CAP, session.lines("c-a"));
    assertEquals(1, session.lines("c-b"));
  }

  @Test
  @DisplayName("One value stopped")
  void oneValueStopped() {
    deploy(properties("tenavu.debug.correlation_ids", "c-a", "tenavu.debug.business_keys", "ORD-1",
        "tenavu.debug.until", UNTIL));
    session.preset("c-a", DebugSession.CAP);
    DebugSession.Match match = session.match("c-a", "ORD-1", keys, "e");
    assertEquals(List.of("c-a"), session.stoppedOf(match));
    session.emit(session.ask(match), new LogEvent.Built(Map.of(), "{}"), SINK);
    assertEquals(1, debugLogger.messages.size());
    assertEquals(DebugSession.CAP, session.lines("c-a"));
    assertEquals(1, session.lines("ORD-1"));
  }

  // Held lines

  @Test
  @DisplayName("Held line after expiry")
  void heldLineAfterExpiry() {
    AutomaticFlows flows = deploy(correlation("c-a"), holding());
    Event event = event("a", new Request("ORD-1"));
    flows.started("orders", event);
    assertEquals(List.of(), logger.messages);
    clock.set(Instant.parse("2026-12-06T13:00:01Z"));
    flows.ended("orders", event, false);
    assertEquals(2, logger.messages.size());
    assertEquals(List.of(), debugLogger.messages);
    assertEquals(0, session.lines("c-a"));
  }

  @Test
  @DisplayName("Held line after the category lost DEBUG")
  void heldLineAfterTheCategoryLostDebug() {
    AutomaticFlows flows = deploy(correlation("c-a"), holding());
    Event event = event("a", new Request("ORD-1"));
    flows.started("orders", event);
    debugLogger.debug = false;
    flows.ended("orders", event, false);
    assertEquals(2, logger.messages.size());
    assertEquals(List.of(), debugLogger.messages);
    assertEquals(0, session.lines("c-a"));
  }

  @Test
  @DisplayName("A held line is written with its start, with its time")
  void heldLineWithItsStart() throws InterruptedException {
    AutomaticFlows flows = deploy(correlation("c-a"), holding());
    Event event = event("a", new Request("ORD-1"));
    flows.started("orders", event);
    assertEquals(List.of(), debugLogger.messages);
    Thread.sleep(20);
    flows.ended("orders", event, false);
    assertEquals(2, debugLogger.messages.size());
    assertEquals(line(logger, 0).get("timestamp").asText(), line(debugLogger, 0).get("timestamp").asText());
    assertEquals(2, session.lines("c-a"));
  }

  @Test
  @DisplayName("Takes nothing: the original's duration and no summary")
  void takesNothing() {
    AutomaticFlows flows = deploy(correlation("c-a"));
    run(flows, event("a", new Request("ORD-1")));
    JsonNode original = line(logger, 1);
    JsonNode extra = line(debugLogger, 1);
    assertEquals(original.get("tenavu.duration_ms").asInt(), extra.get("tenavu.duration_ms").asInt());
    assertFalse(extra.has("tenavu.summary"));
    assertEquals(0, starts.size());
  }

  @Test
  @DisplayName("Payload not read: with no session no automatic event has it, and a matched request's extra line does")
  void payloadNotRead() {
    Map<String, String> payload = properties("tenavu.payload.enabled", "true");
    run(deploy(payload), event("p", new Request("ORD-1")));
    assertEquals(2, logger.messages.size());
    logger.messages.forEach(message -> assertFalse(message.contains("\"tenavu.payload\""), message));
    assertEquals(0, debugLogger.messages.size());

    Map<String, String> matched = correlation("c-q");
    matched.put("tenavu.payload.enabled", "true");
    run(deploy(matched), event("q", new Request("ORD-2")));
    assertTrue(line(debugLogger, 0).has("tenavu.payload"));
    assertFalse(line(logger, 2).has("tenavu.payload"));
  }

  private AutomaticFlows heldWithClient() {
    Map<String, String> clients = properties("tenavu.debug.client_ids", "client-1", "tenavu.debug.until", UNTIL);
    AutomaticFlows flows = deploy(clients, holding());
    flows.started("orders", event("h", new Request(Map.of("client_id", "client-1"))));
    return flows;
  }

  @Test
  @DisplayName("Held start: the client mark is made at the held start, and a later event id matches by it")
  void heldStartMarksTheClient() {
    heldWithClient();
    // Held: nothing written yet, and the mark is there.
    assertEquals(0, logger.messages.size());
    assertEquals("client-1", keys.client("h"));
    // An event of the same execution, from a flow or an async block it started (the id below its own).
    assertNotNull(session.match(null, null, keys, "h_1"));
    assertNull(session.match(null, null, keys, "other"));
  }

  @Test
  @DisplayName("Held start replaced by a hand-written one: its line is dropped and the mark stays")
  void cancelStartKeepsTheMark() {
    heldWithClient();
    // What LogOperations does for a start written by hand: the held start and its extra line are dropped.
    executions.find("h").cancelStart();
    assertEquals("client-1", keys.client("h"));
    assertNotNull(session.match(null, null, keys, "h_1"));
    executions.find("h").writeStart();
    assertEquals(0, logger.messages.size());
    assertEquals(0, debugLogger.messages.size());
  }
}
