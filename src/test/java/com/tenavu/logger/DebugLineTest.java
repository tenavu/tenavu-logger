/*
 * The extra line of a debug session without a runtime: what the event builder gives it (the floor,
 * the size, no empty line) and what the scope of an outbound call gives it (the payload only of a
 * call whose connector is known and is not db, the response headers of a failed call, no line for
 * an event written at DEBUG). The session, the scope and the builder are real; the chain and the
 * message are fakes. Each test is named after a scenario of the debug-session spec; the applications of
 * tenavu/tenavu-tests, src/it/tenavu-logger, prove the rest in a runtime.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import com.tenavu.logger.internal.policy.DataPolicy;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.runtime.api.metadata.MediaType;
import org.mule.runtime.extension.api.runtime.operation.Result;
import org.mule.runtime.extension.api.runtime.process.CompletionCallback;
import org.mule.runtime.extension.api.runtime.route.Chain;

class DebugLineTest {

  private static final DataPolicy POLICY =
      DataPolicy.load(new URLClassLoader(new URL[0], null), name -> Optional.empty());
  private static final Instant NOW = Instant.parse("2026-12-06T12:00:00Z");
  private static final Warnings SINK = (field, rule, message) -> { };

  /** The attributes of an HTTP response. */
  public static final class Response {
    public int getStatusCode() {
      return 200;
    }

    public Map<String, String> getHeaders() {
      return Map.of("content-type", "application/json");
    }
  }

  /** The attributes of a failed HTTP response. */
  public static final class NotFound {
    public int getStatusCode() {
      return 404;
    }

    public Map<String, String> getHeaders() {
      return Map.of("content-type", "text/plain");
    }
  }

  private final RecordingLogger debugLogger = new RecordingLogger(true);
  private final List<String> written = new ArrayList<>();
  private final List<Severity> levels = new ArrayList<>();
  private boolean enabled = true;
  private TraceContext trace;

  private final DebugSession session = new DebugSession(() -> NOW, note -> { });

  private DebugSession.Probe probe() {
    session.configure(DebugSession.parse(name -> Optional.ofNullable(Map.of(DebugSession.UNTIL,
        "2026-12-06T13:00:00Z", DebugSession.CORRELATION_IDS, "c-1").get(name)), NOW.minusSeconds(60)), debugLogger);
    return session.probe("c-1", null, new BusinessKeys(), "e");
  }

  private static Result<Object, Object> result(String body, Object attributes) {
    return new Result<>() {
      @Override
      public Object getOutput() {
        return body;
      }

      @Override
      public Optional<Object> getAttributes() {
        return Optional.ofNullable(attributes);
      }

      @Override
      public Optional<MediaType> getMediaType() {
        return Optional.of(MediaType.APPLICATION_JSON);
      }

      @Override
      public OptionalLong getByteLength() {
        return OptionalLong.empty();
      }
    };
  }

  private static Chain chain(Result<Object, Object> success, Throwable failure) {
    return new Chain() {
      @Override
      @SuppressWarnings({"unchecked", "rawtypes"})
      public void process(Consumer<Result> onSuccess, BiConsumer<Throwable, Result> onError) {
        if (failure == null) {
          onSuccess.accept(success);
        } else {
          onError.accept(failure, null);
        }
      }

      @Override
      @SuppressWarnings("rawtypes")
      public void process(Object payload, Object attributes, Consumer<Result> onSuccess,
          BiConsumer<Throwable, Result> onError) {
        throw new UnsupportedOperationException();
      }

      @Override
      @SuppressWarnings("rawtypes")
      public void process(Result input, Consumer<Result> onSuccess, BiConsumer<Throwable, Result> onError) {
        throw new UnsupportedOperationException();
      }
    };
  }

  private void call(String connector, boolean payloadEnabled, Severity level, Throwable failure) {
    LogEvent.Context context = new LogEvent.Context("orders-api", null, "test", "c-1", "flow", payloadEnabled).with(trace);
    OutboundCall.Sink sink = new OutboundCall.Sink() {
      @Override
      public boolean isEnabled(Severity severity) {
        return enabled;
      }

      @Override
      public void write(Severity severity, LogEvent.Built event) {
        written.add(event.json());
        levels.add(severity);
      }
    };
    CallFields.Target target = new CallFields.Target(connector, "db".equals(connector) ? "select" : "request", null, false,
        AttributesRule.HTTP_ONLY, false);
    ContentReader.Source sent = new ContentReader.Source("{\"order\":1}", "application/json", StandardCharsets.UTF_8);
    OutboundCall events = new OutboundCall(new LogEvent(POLICY, SINK), context, SINK, sink, level,
        new OutboundCall.Parameters(null, null, null, null, null, sent, null, target, List.of("content-type"), null),
        new CallFields(new ContextReader()), OutboundCall.Calls.NONE, probe());
    Ending ending = new Ending();
    events.run(chain(result("{\"ok\":true}", new Response()), failure), ending);
  }

  /** The end of the call: what the flow gets is not the point here. */
  private static final class Ending implements CompletionCallback<Object, Object> {
    @Override
    public void success(Result<Object, Object> value) {
      // Nothing.
    }

    @Override
    public void error(Throwable value) {
      // Nothing.
    }
  }

  private JsonNode extra(int index) {
    return EventSchema.valid(debugLogger.messages.get(index));
  }

  @Test
  @DisplayName("Below the level")
  void belowTheLevel() {
    enabled = false;
    call("http", true, Severity.INFO, null);
    assertEquals(List.of(), written);
    assertEquals(2, debugLogger.messages.size());
    assertEquals("client.start", extra(0).get("tenavu.trace_point").asText());
    assertEquals("client.end", extra(1).get("tenavu.trace_point").asText());
    assertTrue(extra(1).get("tenavu.debug_session").asBoolean());
    assertEquals("DEBUG", extra(1).get("severity_text").asText());
  }

  @Test
  @DisplayName("Lines of a scope count for the value, and the cap holds")
  void scopeLinesAreCounted() {
    probe();
    call("http", true, Severity.INFO, null);
    assertEquals(2, session.lines("c-1"));
  }

  @Test
  @DisplayName("Scope, Debug extra line: every line of the call has the same ids, a failed one too")
  void traceIdsOnEveryLine() {
    trace = TraceContext.parse("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
    probe();
    call("http", true, Severity.INFO, null);
    call("http", true, Severity.INFO, new IllegalStateException("refused"));
    assertFalse(debugLogger.messages.isEmpty(), "no extra line");
    assertFalse(written.isEmpty(), "no line written");
    List<String> lines = new ArrayList<>(written);
    lines.addAll(debugLogger.messages);
    for (String line : lines) {
      assertTrue(line.contains("\"trace_id\":\"4bf92f3577b34da6a3ce929d0e0e4736\"")
          && line.contains("\"span_id\":\"00f067aa0ba902b7\""), line);
    }
  }

  @Test
  @DisplayName("Cap on the scope path")
  void scopeCap() {
    probe();
    session.preset("c-1", 999);
    call("http", true, Severity.INFO, null);
    // The call builds its probe again, over the same session: the start took the last line.
    assertEquals(1, debugLogger.messages.size());
    assertEquals(1000, session.lines("c-1"));
  }

  @Test
  @DisplayName("Already at DEBUG")
  void alreadyAtDebug() {
    call("http", true, Severity.DEBUG, null);
    assertEquals(2, written.size());
    assertEquals(List.of(), debugLogger.messages);
  }

  @Test
  @DisplayName("Payload of a call")
  void payloadOfACall() {
    call("http", true, Severity.INFO, null);
    assertEquals(2, written.size());
    assertFalse(EventSchema.valid(written.get(1)).has("tenavu.payload"));
    assertEquals(2, debugLogger.messages.size());
    assertEquals(1, extra(0).get("tenavu.payload").get("order").asInt());
    assertEquals("true", extra(1).get("tenavu.payload").get("ok").toString());
    assertEquals("application/json", extra(1).get("http.response.header.content-type").get(0).asText());
  }

  @Test
  @DisplayName("Payload off")
  void payloadOff() {
    call("http", false, Severity.INFO, null);
    assertEquals(1, debugLogger.messages.size());
    assertEquals("client.end", extra(0).get("tenavu.trace_point").asText());
    assertFalse(extra(0).has("tenavu.payload"));
    assertTrue(extra(0).has("http.response.header.content-type"));
  }

  @Test
  @DisplayName("Payload of a db call")
  void payloadOfADbCall() {
    call("db", true, Severity.INFO, null);
    assertEquals(2, written.size());
    // Nothing is left to add, so neither line is written.
    assertEquals(List.of(), debugLogger.messages);
  }

  @Test
  @DisplayName("Unknown connector")
  void unknownConnector() {
    call(null, true, Severity.INFO, null);
    assertEquals(List.of(), debugLogger.messages);
  }

  @Test
  @DisplayName("Failed call")
  void failedCall() {
    call("http", true, Severity.INFO, new Fakes.FailedResponse("not found", new NotFound()));
    // The original is at ERROR with no header; the extra line has the response headers and no payload.
    assertEquals(2, written.size());
    assertEquals(Severity.ERROR, levels.get(1));
    assertFalse(EventSchema.valid(written.get(1)).has("http.response.header.content-type"));
    JsonNode end = extra(1);
    assertEquals("client.end", end.get("tenavu.trace_point").asText());
    assertEquals("text/plain", end.get("http.response.header.content-type").get(0).asText());
    assertFalse(end.has("tenavu.payload"));
    assertEquals(404, end.get("http.response.status_code").asInt());
  }

  // The builder

  private static LogEvent.Fields start(String headerList) {
    Object attributes = new Request();
    String[] names = headerList.split(",");
    TracePointFields.Derived derived = new TracePointFields(new ContextReader()).derive(
        new TracePointFields.Inputs(TracePoints.SERVER_START, Severity.DEBUG, attributes, TracePointFields.Held.NONE,
            null, null, null, null, List.of(names), null), SINK);
    return new LogEvent.Fields("start", null, TracePoints.SERVER_START, null, null, null, null, null, null, derived);
  }

  /** The attributes of an HTTP request, read by getter name. */
  public static final class Request {
    public String getMethod() {
      return "POST";
    }

    public Map<String, String> getHeaders() {
      return Map.of("authorization", "Bearer secret", "accept", "application/json", "client_id", "client-1");
    }

    public String getQueryString() {
      return "a=1&client_secret=hunter2";
    }
  }

  @Test
  @DisplayName("Floor holds")
  void floorHolds() {
    LogEvent.Context context = new LogEvent.Context("orders-api", null, "test", "c-1", "flow", true);
    LogEvent.Fields fields = start("authorization,accept");
    LogEvent.Fields withPayload = new LogEvent.Fields("start", null, TracePoints.SERVER_START, null, null, null,
        new ContentReader.Source("{\"card\":\"4111 1111 1111 1111\"}", "application/json", StandardCharsets.UTF_8),
        null, null, fields.derived());
    LogEvent.Built built = new LogEvent(POLICY, SINK).extra(context, Severity.INFO, withPayload, NOW);
    JsonNode line = EventSchema.valid(built.json());
    assertTrue(line.get("tenavu.debug_session").asBoolean());
    assertFalse(built.json().contains("4111"));
    assertFalse(built.json().contains("hunter2"));
    assertFalse(line.has("http.request.header.authorization"));
    assertEquals("application/json", line.get("http.request.header.accept").get(0).asText());
    assertEquals("a=1&client_secret=REDACTED", line.get("url.query").asText());
    assertFalse(line.has("tenavu.summary"));
  }

  @Test
  @DisplayName("Payload over the limit")
  void payloadOverTheLimit() {
    LogEvent.Context context = new LogEvent.Context("orders-api", null, "test", "c-1", "flow", true);
    String big = "{\"text\":\"" + "x".repeat(9000) + "\"}";
    LogEvent.Fields fields = new LogEvent.Fields("start", null, TracePoints.SERVER_START, null, null, null,
        new ContentReader.Source(big, "application/json", StandardCharsets.UTF_8), null, null,
        start("accept").derived());
    LogEvent.Built built = new LogEvent(POLICY, SINK).extra(context, Severity.INFO, fields, NOW);
    JsonNode line = EventSchema.valid(built.json());
    assertTrue(line.get("tenavu.truncated").asBoolean());
    assertFalse(line.has("tenavu.payload"));
    assertTrue(line.has("http.request.header.accept"));
    assertTrue(built.json().getBytes(StandardCharsets.UTF_8).length <= LogEvent.MAX_BYTES);
  }

  @Test
  @DisplayName("Nothing to add")
  void nothingToAdd() {
    LogEvent.Context context = new LogEvent.Context("orders-api", null, "test", "c-1", "flow", false);
    LogEvent.Fields fields = new LogEvent.Fields("end", null, TracePoints.SERVER_END, null, null, null,
        new ContentReader.Source("{\"a\":1}", "application/json", StandardCharsets.UTF_8), null, null,
        TracePointFields.Derived.NONE);
    // The payload is not enabled, and a server.end has no header or query to add.
    assertNull(new LogEvent(POLICY, SINK).extra(context, Severity.INFO, fields, NOW));
    // An empty payload is nothing either.
    LogEvent.Context enabled = new LogEvent.Context("orders-api", null, "test", "c-1", "flow", true);
    LogEvent.Fields empty = new LogEvent.Fields("end", null, TracePoints.SERVER_END, null, null, null,
        new ContentReader.Source("", "text/plain", StandardCharsets.UTF_8), null, null, TracePointFields.Derived.NONE);
    assertNull(new LogEvent(POLICY, SINK).extra(enabled, Severity.INFO, empty, NOW));
  }

  @Test
  @DisplayName("Application attributes keep the original's severity")
  void attributesKeepTheOriginalSeverity() {
    LogEvent.Context context = new LogEvent.Context("orders-api", null, "test", "c-1", "flow", true);
    LogEvent.Fields fields = new LogEvent.Fields("start", null, TracePoints.SERVER_START, null, null, null, null,
        Map.of("exception.stacktrace", "at x", "tenavu.debug_session", false), null, start("accept").derived());
    List<String> notes = new ArrayList<>();
    LogEvent.Built built = new LogEvent(POLICY, (field, rule, message) -> notes.add(rule)).extra(context,
        Severity.INFO, fields, NOW);
    JsonNode line = EventSchema.valid(built.json());
    assertFalse(line.has("exception.stacktrace"));
    assertTrue(line.get("tenavu.debug_session").asBoolean());
    assertTrue(notes.contains("stacktrace") && notes.contains("reserved"), notes.toString());
  }
}
