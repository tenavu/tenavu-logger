/*
 * What the hand-written operations ask of the debug session (log, log-to-target): the client mark
 * at a server.start and the extra line of an event, over a real session, with a clock that is passed
 * in. They show that the gate, the match and the cap are asked on this path (a line that skips the
 * ticket is not counted and not capped), that nothing is read when the category is below DEBUG, and
 * that nothing is looked up for a request that matches no correlation id when only those are held.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenavu.logger.internal.policy.DataPolicy;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DebugLinesTest {

  private static final DataPolicy POLICY =
      DataPolicy.load(new URLClassLoader(new URL[0], null), name -> Optional.empty());
  private static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");
  private static final Warnings SINK = (field, rule, message) -> { };

  private final List<String> notes = new ArrayList<>();
  private final DebugSession session = new DebugSession(() -> NOW, notes::add);
  private final BusinessKeys keys = new BusinessKeys();
  private final DebugLines lines = new DebugLines(session, keys, new ContextReader());
  private final LogEvent events = new LogEvent(POLICY, SINK);

  private void configure(RecordingLogger logger, String... pairs) {
    Map<String, String> properties = new HashMap<>(Map.of(DebugSession.UNTIL, "2026-12-06T13:00:00Z"));
    for (int i = 0; i < pairs.length; i += 2) {
      properties.put(pairs[i], pairs[i + 1]);
    }
    session.configure(DebugSession.parse(name -> Optional.ofNullable(properties.get(name)), NOW.minusSeconds(60)),
        logger);
  }

  private static LogEvent.Context context(TracePointFields.Trail trail) {
    return new LogEvent.Context("orders-api", null, "test", "c-1", "flow", true, null, trail);
  }

  private final AtomicInteger fieldReads = new AtomicInteger();
  private final AtomicInteger contextReads = new AtomicInteger();

  private LogEvent.Context counted(TracePointFields.Trail trail) {
    contextReads.incrementAndGet();
    return context(trail);
  }

  private LogEvent.Fields counting() {
    fieldReads.incrementAndGet();
    return fields();
  }

  private static LogEvent.Fields fields() {
    ContentReader.Source payload = new ContentReader.Source("{\"order\":1}", "application/json",
        StandardCharsets.UTF_8);
    return new LogEvent.Fields("m", null, "server.start", null, null, null, payload, null, null, null);
  }

  /** The line of an event written at INFO, as log and log-to-target ask for it. */
  private void line(String correlationId, AtomicInteger lookups, TracePointFields.Trail known) {
    lines.line(correlationId, "e", Severity.INFO, true, NOW, known, () -> {
      lookups.incrementAndGet();
      return TracePointFields.Trail.NONE;
    }, this::counted, this::counting, events, SINK);
  }

  @Test
  @DisplayName("Line of a log: gated, matched, counted")
  void logLine() {
    RecordingLogger debug = new RecordingLogger(true);
    configure(debug, DebugSession.CORRELATION_IDS, "c-1");
    line("c-1", new AtomicInteger(), null);
    assertEquals(1, debug.messages.size());
    assertEquals(1, session.lines("c-1"));
    line("c-other", new AtomicInteger(), null);
    assertEquals(1, debug.messages.size());
    assertEquals(1, session.lines("c-1"));
  }

  @Test
  @DisplayName("Line of a log-to-target: the key is known, nothing is looked up, and it is counted")
  void logToTargetLine() {
    RecordingLogger debug = new RecordingLogger(true);
    configure(debug, DebugSession.CORRELATION_IDS, "c-1");
    AtomicInteger lookups = new AtomicInteger();
    line("c-1", lookups, TracePointFields.Trail.NONE);
    assertEquals(1, debug.messages.size());
    assertEquals(1, session.lines("c-1"));
    assertEquals(0, lookups.get());
  }

  @Test
  @DisplayName("Line cap on the hand-written path")
  void cap() {
    RecordingLogger debug = new RecordingLogger(true);
    configure(debug, DebugSession.CORRELATION_IDS, "c-1");
    session.preset("c-1", 999);
    line("c-1", new AtomicInteger(), null);
    line("c-1", new AtomicInteger(), null);
    assertEquals(1, debug.messages.size());
    assertEquals(1000, session.lines("c-1"));
    assertEquals(1, notes.stream().filter(note -> note.contains("reached 1000")).count());
  }

  @Test
  @DisplayName("Category below DEBUG: no line, nothing counted, nothing looked up")
  void categoryBelowDebug() {
    RecordingLogger quiet = new RecordingLogger(false);
    configure(quiet, DebugSession.CORRELATION_IDS, "c-1");
    AtomicInteger lookups = new AtomicInteger();
    line("c-1", lookups, null);
    assertEquals(0, quiet.messages.size());
    assertEquals(0, session.lines("c-1"));
    assertEquals(0, lookups.get());
    // The gate is off: nothing is read for the line either.
    assertEquals(0, fieldReads.get());
    assertEquals(0, contextReads.get());
  }

  @Test
  @DisplayName("Client mark: made after a hand-written server.start, and not with the category below DEBUG")
  void clientMark() {
    RecordingLogger debug = new RecordingLogger(true);
    configure(debug, DebugSession.CLIENT_IDS, "client-1");
    Object attributes = new DebugSessionTest.Request(Map.of("client_id", "client-1"));
    lines.markClient("server.end", "e1", attributes, SINK);
    assertNull(keys.client("e1"));
    lines.markClient("server.start", "e1", attributes, SINK);
    assertEquals("client-1", keys.client("e1"));

    DebugSession other = new DebugSession(() -> NOW, notes::add);
    BusinessKeys otherKeys = new BusinessKeys();
    Map<String, String> properties = Map.of(DebugSession.UNTIL, "2026-12-06T13:00:00Z", DebugSession.CLIENT_IDS,
        "client-1");
    other.configure(DebugSession.parse(name -> Optional.ofNullable(properties.get(name)), NOW.minusSeconds(60)),
        new RecordingLogger(false));
    new DebugLines(other, otherKeys, new ContextReader()).markClient("server.start", "e2", attributes, SINK);
    assertNull(otherKeys.client("e2"));
  }

  @Test
  @DisplayName("Only correlation ids: the key is looked up for a request that matches, not for the others")
  void lookupOnlyOnAMatch() {
    configure(new RecordingLogger(true), DebugSession.CORRELATION_IDS, "c-1");
    AtomicInteger lookups = new AtomicInteger();
    line("c-other", lookups, null);
    assertEquals(0, lookups.get());
    line("c-1", lookups, null);
    assertEquals(1, lookups.get());
  }

  @Test
  @DisplayName("Business keys held: the key is looked up for every event")
  void lookupWhenKeysAreHeld() {
    configure(new RecordingLogger(true), DebugSession.BUSINESS_KEYS, "ORDER-1");
    AtomicInteger lookups = new AtomicInteger();
    line("c-other", lookups, null);
    assertEquals(1, lookups.get());
    assertTrue(session.lines("ORDER-1") == 0);
  }

  @Test
  @DisplayName("Reading fails inside the session's own code: the line is left out, with the class only")
  void failureInTheSessionsOwnCode() {
    RecordingLogger debug = new RecordingLogger(true);
    configure(debug, DebugSession.CORRELATION_IDS, "c-1");
    List<String> warned = new ArrayList<>();
    lines.line("c-1", "e", Severity.INFO, true, NOW, null, () -> {
      throw new IllegalStateException("synthetic-secret");
    }, DebugLinesTest::context, DebugLinesTest::fields, events, (field, rule, message) -> warned.add(message));
    assertEquals(0, debug.messages.size());
    assertEquals(1, warned.size());
    assertTrue(warned.get(0).contains("java.lang.IllegalStateException"), warned.get(0));
    assertTrue(!warned.get(0).contains("synthetic-secret"), warned.get(0));
  }

  @Test
  @DisplayName("Nothing is read before the gate and the cap: no match and cap reached read nothing, a match reads once")
  void readsOnlyAfterTheTicket() {
    // No match.
    configure(new RecordingLogger(true), DebugSession.CORRELATION_IDS, "c-1");
    line("c-other", new AtomicInteger(), null);
    assertEquals(0, fieldReads.get());
    assertEquals(0, contextReads.get());
    // The cap reached.
    session.preset("c-1", 1000);
    line("c-1", new AtomicInteger(), null);
    assertEquals(0, fieldReads.get());
    assertEquals(0, contextReads.get());
    // A match below the cap.
    session.preset("c-1", 0);
    line("c-1", new AtomicInteger(), null);
    assertEquals(1, fieldReads.get());
    assertEquals(1, contextReads.get());
  }

  @Test
  @DisplayName("A looked-up trail: a business-key session matches through it, and a correlation line carries the key")
  void lookedUpTrail() {
    RecordingLogger debug = new RecordingLogger(true);
    configure(debug, DebugSession.BUSINESS_KEYS, "ORDER-1");
    lines.line("c-other", "e", Severity.INFO, true, NOW, null, () -> new TracePointFields.Trail("ORDER-1", false),
        this::counted, this::counting, events, SINK);
    assertEquals(1, debug.messages.size());
    assertEquals(1, session.lines("ORDER-1"));
    assertTrue(debug.messages.get(0).contains("\"tenavu.business.key\":\"ORDER-1\""), debug.messages.get(0));

    RecordingLogger other = new RecordingLogger(true);
    configure(other, DebugSession.CORRELATION_IDS, "c-1");
    lines.line("c-1", "e", Severity.INFO, true, NOW, null, () -> new TracePointFields.Trail("ORDER-1", false),
        this::counted, this::counting, events, SINK);
    assertEquals(1, other.messages.size());
    assertTrue(other.messages.get(0).contains("\"tenavu.business.key\":\"ORDER-1\""), other.messages.get(0));
  }

  @Test
  @DisplayName("Only client ids: a request that matches nothing does no key lookup")
  void clientOnlyLooksNothingUp() {
    configure(new RecordingLogger(true), DebugSession.CLIENT_IDS, "client-1");
    AtomicInteger lookups = new AtomicInteger();
    line("c-1", lookups, null);
    assertEquals(0, lookups.get());
    assertEquals(0, fieldReads.get());
    // Marked by its start: a match, and then the key is looked up for the line.
    keys.mark("e", "client-1", SINK);
    line("c-1", lookups, null);
    assertEquals(1, lookups.get());
    assertEquals(1, fieldReads.get());
  }
}
