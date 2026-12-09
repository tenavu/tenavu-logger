/*
 * The event built from the parameters, without a runtime. Each test is named after a scenario
 * of the log-operation spec, and every event is checked against the pinned schema.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;

import com.tenavu.logger.internal.policy.CapturingLogs;
import com.tenavu.logger.internal.policy.DataPolicy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mule.runtime.api.streaming.CursorProvider;
import org.mule.runtime.api.streaming.bytes.CursorStream;
import org.mule.runtime.api.streaming.bytes.CursorStreamProvider;
import org.mule.runtime.api.streaming.bytes.CursorStreamProvider;

class LogEventTest {

  /** A synthetic test card number that passes Luhn. */
  private static final String PAN = "4111111111111111";
  private static final String EMAIL = "synthetic.person@example.com";
  private static final Instant NOW = Instant.parse("2026-12-03T10:15:30.1234567Z");

  /** The application has no files: the contract's defaults apply. */
  private static final DataPolicy POLICY =
      DataPolicy.load(new URLClassLoader(new URL[0], null), name -> Optional.empty());

  private final List<String> warnings = new ArrayList<>();
  private final Warnings sink = (field, rule, message) -> warnings.add(field + "|" + rule + "|" + message);
  private String line;

  @Test
  @DisplayName("Inside a trace, sampled or not: the event has both ids and is valid")
  void traceIds() {
    Call call = new Call();
    call.message = "traced";
    call.trace = TraceContext.parse("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-00");
    JsonNode event = log(call);
    assertEquals("4bf92f3577b34da6a3ce929d0e0e4736", event.get("trace_id").asText());
    assertEquals("00f067aa0ba902b7", event.get("span_id").asText());
  }

  @BeforeEach
  void clearLogs() {
    CapturingLogs.messages().clear();
  }

  /** The parameters of one call; only what a test sets is given. */
  private static final class Call {
    private String message = "synthetic message";
    private String eventName;
    private String tracePoint;
    private String processStage;
    private String outcome;
    private ContentReader.Source content;
    private ContentReader.Source payload;
    private Map<String, Object> attributes;
    private Severity severity = Severity.INFO;
    private boolean payloadEnabled;
    private TraceContext trace;
  }

  private JsonNode log(Call call) {
    LogEvent.Context context = new LogEvent.Context("orders-api", "1.2.3", "test", "correlation-1",
        "orders-flow", call.payloadEnabled).with(call.trace);
    LogEvent.Fields fields = new LogEvent.Fields(call.message, call.eventName, call.tracePoint,
        call.processStage, call.outcome, call.content, call.payload, call.attributes);
    line = new LogEvent(POLICY, sink).line(context, call.severity, fields, NOW);
    return EventSchema.valid(line);
  }

  private static ContentReader.Source source(Object value, String mediaType) {
    return new ContentReader.Source(value, mediaType, StandardCharsets.UTF_8);
  }

  private static ContentReader.Source json(String text) {
    return source(text, "application/json");
  }

  private static Map<String, Object> map(Object... pairs) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      map.put((String) pairs[i], pairs[i + 1]);
    }
    return map;
  }

  private static List<String> names(JsonNode node) {
    List<String> names = new ArrayList<>();
    node.fieldNames().forEachRemaining(names::add);
    return names;
  }

  private static List<String> texts(JsonNode array) {
    List<String> texts = new ArrayList<>();
    array.forEach(item -> texts.add(item.asText()));
    return texts;
  }

  /** Everything that could have been logged by this call. */
  private String everythingLogged() {
    return line + "\n" + String.join("\n", warnings) + "\n" + String.join("\n", CapturingLogs.messages());
  }

  @Test
  @DisplayName("Empty message")
  void emptyMessage() {
    for (String message : new String[] {"", null}) {
      Call call = new Call();
      call.message = message;
      JsonNode event = log(call);
      assertEquals("", event.get("body").asText());
    }
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Minimal call: the envelope and nothing else")
  void envelope() {
    JsonNode event = log(new Call());
    assertEquals(List.of("timestamp", "severity_text", "severity_number", "body", "service.name",
        "service.version", "deployment.environment.name", "tenavu.contract.version",
        "tenavu.correlation_id", "tenavu.flow.name"), names(event));
    assertEquals("2026-12-03T10:15:30.123Z", event.get("timestamp").asText());
    assertEquals(9, event.get("severity_number").asInt());
  }

  @Test
  @DisplayName("Unknown level")
  void unknownLevel() {
    assertEquals(Severity.INFO, Severity.of("FATAL", sink));
    assertEquals(1, warnings.size());
    assertTrue(warnings.get(0).startsWith("level|"), warnings.get(0));
    assertFalse(warnings.get(0).contains("FATAL"));
    warnings.clear();
    assertEquals(Severity.INFO, Severity.of(null, sink));
    assertEquals(Severity.INFO, Severity.of("", sink));
    assertEquals(Severity.ERROR, Severity.of("ERROR", sink));
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("All set")
  void allSet() {
    Call call = new Call();
    call.eventName = "orders.order_received";
    call.tracePoint = "server.start";
    call.processStage = "validation";
    call.outcome = "success";
    JsonNode event = log(call);
    assertEquals("orders.order_received", event.get("otel.event.name").asText());
    assertEquals("server.start", event.get("tenavu.trace_point").asText());
    assertEquals("validation", event.get("tenavu.process.stage").asText());
    assertEquals("success", event.get("tenavu.outcome").asText());
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Rejected values")
  void rejectedValues() {
    Call call = new Call();
    call.eventName = "tenavu.audit";
    call.outcome = "Not Ok";
    call.tracePoint = "START";
    JsonNode event = log(call);
    assertFalse(event.has("otel.event.name"));
    assertFalse(event.has("tenavu.outcome"));
    assertFalse(event.has("tenavu.trace_point"));
    assertEquals(List.of("eventName", "tracePoint", "outcome"),
        warnings.stream().map(warning -> warning.substring(0, warning.indexOf('|'))).toList());
    assertFalse(String.join("\n", warnings).contains("Not Ok"));
    assertFalse(String.join("\n", warnings).contains("START"));
  }

  @Test
  @DisplayName("Masked into an invalid value")
  void maskedIntoAnInvalidValue() {
    Call call = new Call();
    call.outcome = "a" + PAN;
    JsonNode event = log(call);
    assertFalse(event.has("tenavu.outcome"));
    assertTrue(texts(event.get("tenavu.masked_fields")).contains("tenavu.outcome"));
    assertEquals(1, warnings.size());
    assertFalse(everythingLogged().contains(PAN));
  }

  @Test
  @DisplayName("Upper case")
  void upperCase() {
    Call call = new Call();
    call.processStage = "CARD_AUTHORISATION";
    assertEquals("card_authorisation", log(call).get("tenavu.process.stage").asText());
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Masked stage")
  void maskedStage() {
    Call call = new Call();
    call.processStage = EMAIL;
    JsonNode event = log(call);
    assertEquals("redacted", event.get("tenavu.process.stage").asText());
    assertTrue(texts(event.get("tenavu.masked_fields")).contains("tenavu.process.stage"));
    assertFalse(everythingLogged().contains(EMAIL));
  }

  @Test
  @DisplayName("Nothing left")
  void nothingLeft() {
    Call call = new Call();
    call.processStage = "--";
    assertFalse(log(call).has("tenavu.process.stage"));
    assertEquals(1, warnings.size());
    assertTrue(warnings.get(0).startsWith("processStage|"), warnings.get(0));
    // An empty stage adds no field and no warning, as any optional parameter.
    warnings.clear();
    call.processStage = "";
    assertFalse(log(call).has("tenavu.process.stage"));
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Semantic convention attributes")
  void semanticConventionAttributes() {
    Call call = new Call();
    call.attributes = map("http.request.method", "POST", "com.acme.order_id", "A-1",
        "http.response.status_code", 201, "com.acme.ratio", 1.5, "com.acme.flags", List.of(true, false),
        "error.type", "HTTP:TIMEOUT", "com.acme.absent", null);
    JsonNode event = log(call);
    assertEquals("POST", event.get("http.request.method").asText());
    assertEquals("A-1", event.get("com.acme.order_id").asText());
    assertEquals(201, event.get("http.response.status_code").asInt());
    assertEquals("1.5", event.get("com.acme.ratio").asText());
    assertEquals(2, event.get("com.acme.flags").size());
    assertEquals("HTTP:TIMEOUT", event.get("error.type").asText());
    assertFalse(event.has("com.acme.absent"));
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Rejected entries")
  void rejectedEntries() {
    Call call = new Call();
    call.attributes = map("service.name", "other", "tenavu.outcome", "success",
        "trace_id", "4bf92f3577b34da6a3ce929d0e0e4736", "orderId", "A-1",
        "http.response.status_code", "abc");
    JsonNode event = log(call);
    assertEquals("orders-api", event.get("service.name").asText());
    for (String field : List.of("tenavu.outcome", "trace_id", "orderId", "http.response.status_code")) {
      assertFalse(event.has(field), field);
    }
    assertEquals(List.of("filled", "key", "reserved", "schema", "trace"),
        warnings.stream().map(warning -> warning.split("\\|")[1]).sorted().toList());
    assertTrue(warnings.stream().allMatch(warning -> warning.startsWith("attributes|")));
    assertFalse(String.join("\n", warnings).contains("4bf92f3577b34da6a3ce929d0e0e4736"));
    assertFalse(String.join("\n", warnings).contains("abc"));
  }

  @Test
  @DisplayName("Keys a call never writes")
  void keysACallNeverWrites() {
    Call debug = new Call();
    debug.severity = Severity.DEBUG;
    debug.attributes = map("db.query.text", "SELECT * FROM customers", "file.name", "customer-jane.txt");
    JsonNode atDebug = log(debug);
    assertFalse(atDebug.has("db.query.text"));
    assertEquals("customer-jane.txt", atDebug.get("file.name").asText());

    Call info = new Call();
    info.attributes = map("file.name", "customer-jane.txt", "file.path", "/in/customer-jane.txt",
        "file.directory", "/in");
    JsonNode atInfo = log(info);
    for (String key : List.of("file.name", "file.path", "file.directory")) {
      assertFalse(atInfo.has(key), key);
    }
    assertFalse(line.contains("customer-jane"), line);
    // One rule each, so the runtime's one warning per element and rule names both.
    assertEquals(List.of("attributes|never-statement", "attributes|never-file"), warnings.stream()
        .map(warning -> warning.split("\\|")[0] + "|" + warning.split("\\|")[1]).distinct().toList());
    for (String key : List.of("db.query.text", "file.name", "file.path", "file.directory")) {
      assertTrue(warnings.stream().anyMatch(warning -> warning.contains("the attribute " + key + " ")),
          key + ": " + warnings);
    }
  }

  @Test
  @DisplayName("Rejected entries: what the schema rejects as a value")
  void rejectedAttributeValues() {
    for (Object value : new Object[] {List.of(), List.of("a", 1), 99.5, 600}) {
      Call call = new Call();
      call.attributes = map(value instanceof List<?> ? "com.acme.list" : "http.response.status_code", value);
      JsonNode event = log(call);
      assertEquals(10, names(event).stream().filter(name -> !name.equals("tenavu.masked_fields")).count(),
          line);
    }
    assertEquals(4, warnings.size());
  }

  @Test
  @DisplayName("Card number as a key")
  void cardNumberAsAKey() {
    for (String key : new String[] {PAN, "Card " + PAN, "tenavu." + PAN}) {
      Call call = new Call();
      call.attributes = map(key, "x");
      JsonNode event = log(call);
      assertFalse(event.toString().contains(PAN));
      assertFalse(everythingLogged().contains(PAN), everythingLogged());
    }
    assertEquals(3, warnings.size());
    assertTrue(warnings.stream().allMatch(warning -> warning.contains("an attribute is left out")));
  }

  @Test
  @DisplayName("Warnings: a harmless key is named")
  void harmlessKeyIsNamed() {
    Call call = new Call();
    call.attributes = map("orderId", "A-1");
    log(call);
    assertTrue(warnings.get(0).contains("the attribute orderId is left out"), warnings.get(0));
  }

  @Test
  @DisplayName("Masked everywhere")
  void maskedEverywhere() {
    Call call = new Call();
    call.message = "message for " + EMAIL;
    call.processStage = "stage " + EMAIL;
    call.attributes = map("com.acme.contact", EMAIL);
    call.content = json("{\"contact\":\"" + EMAIL + "\"}");
    call.payload = json("{\"contact\":\"" + EMAIL + "\"}");
    call.severity = Severity.DEBUG;
    call.payloadEnabled = true;
    call.tracePoint = "server.start";
    JsonNode event = log(call);
    assertFalse(everythingLogged().contains(EMAIL), line);
    // Body and attributes first, then content, then payload.
    assertEquals(List.of("body", "tenavu.process.stage", "com.acme.contact", "content.contact",
        "payload.contact"), texts(event.get("tenavu.masked_fields")));
  }

  @Test
  @DisplayName("Stack trace at ERROR")
  void stackTraceAtError() {
    Call call = new Call();
    call.severity = Severity.ERROR;
    call.attributes = map("exception.stacktrace", "synthetic trace", "exception.message", "boom");
    JsonNode event = log(call);
    assertFalse(event.has("exception.stacktrace"));
    assertEquals("boom", event.get("exception.message").asText());
    assertEquals(1, warnings.size());

    call.severity = Severity.DEBUG;
    assertEquals("synthetic trace", log(call).get("exception.stacktrace").asText());
  }

  @Test
  @DisplayName("Enabled at DEBUG, INFO or not enabled: the payload is not read otherwise")
  void payloadOnlyWhenAllowed() {
    for (Severity severity : Severity.values()) {
      for (boolean enabled : new boolean[] {true, false}) {
        InputStream stream = new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8));
        Call call = new Call();
        call.severity = severity;
        call.payloadEnabled = enabled;
        call.tracePoint = "server.start";
        call.payload = source(stream, "application/json");
        warnings.clear();
        JsonNode event = log(call);
        boolean allowed = enabled && severity.isDiagnostic();
        assertEquals(allowed, event.has("tenavu.payload"), severity + " " + enabled);
        // A non-repeatable stream is only mentioned where the payload was looked at.
        assertEquals(allowed ? 1 : 0, warnings.size(), severity + " " + enabled);
      }
    }
  }

  @Test
  @DisplayName("Large content")
  void largeContent() {
    Call call = new Call();
    call.content = json("{\"contact\":\"" + EMAIL + "\",\"note\":\"" + "é".repeat(4000) + "\"}");
    JsonNode event = log(call);
    assertFalse(event.has("tenavu.content"));
    assertTrue(event.get("tenavu.truncated").asBoolean());
    assertEquals(List.of("content.contact"), texts(event.get("tenavu.masked_fields")));
    assertTrue(line.getBytes(StandardCharsets.UTF_8).length <= LogEvent.MAX_BYTES);
  }

  @Test
  @DisplayName("Large content: payload goes first, and content stays when that is enough")
  void payloadIsDroppedFirst() {
    Call call = new Call();
    call.severity = Severity.DEBUG;
    call.payloadEnabled = true;
    call.tracePoint = "server.start";
    call.content = json("{\"orderId\":\"A-1\"}");
    call.payload = json("{\"note\":\"" + "x".repeat(8000) + "\"}");
    JsonNode event = log(call);
    assertFalse(event.has("tenavu.payload"));
    assertEquals("A-1", event.get("tenavu.content").get("orderId").asText());
    assertTrue(event.get("tenavu.truncated").asBoolean());
  }

  @Test
  @DisplayName("Large content: the limit counts UTF-8 bytes and is inclusive")
  void limitIsInBytes() {
    Call call = new Call();
    call.message = "";
    log(call);
    int envelope = line.getBytes(StandardCharsets.UTF_8).length;
    call.message = "x".repeat(LogEvent.MAX_BYTES - envelope);
    assertFalse(log(call).has("tenavu.truncated"));
    assertEquals(LogEvent.MAX_BYTES, line.getBytes(StandardCharsets.UTF_8).length);
    call.message = "x".repeat(LogEvent.MAX_BYTES - envelope - 1) + "é";
    assertTrue(log(call).get("tenavu.truncated").asBoolean());
  }

  @Test
  @DisplayName("Large message")
  void largeMessage() {
    Call call = new Call();
    call.message = "x".repeat(9000);
    JsonNode event = log(call);
    assertEquals(call.message, event.get("body").asText());
    assertTrue(event.get("tenavu.truncated").asBoolean());
  }

  @Test
  @DisplayName("Unreadable content")
  void unreadableContent() {
    Call call = new Call();
    call.content = source(new CursorStreamProvider() {
      @Override
      public CursorStream openCursor() {
        throw new IllegalStateException("cannot read " + PAN);
      }

      @Override
      public void close() {
        // Nothing to close.
      }

      @Override
      public void releaseResources() {
        // Nothing to release.
      }

      @Override
      public boolean isClosed() {
        return false;
      }
    }, "application/json");
    JsonNode event = log(call);
    assertEquals("[REDACTED]", event.get("tenavu.content").asText());
    assertEquals(1, warnings.size());
    assertTrue(warnings.get(0).startsWith("content|"));
    assertTrue(warnings.get(0).contains("java.lang.IllegalStateException"), warnings.get(0));
    assertFalse(everythingLogged().contains(PAN));
  }

  @Test
  @DisplayName("Two megabytes")
  void twoMegabytes() {
    Call call = new Call();
    String document = "{\"note\":\"" + "x".repeat(2 * 1024 * 1024) + "\"}";
    for (Object value : new Object[] {document, document.getBytes(StandardCharsets.UTF_8)}) {
      call.content = source(value, "application/json");
      warnings.clear();
      assertEquals("[REDACTED]", log(call).get("tenavu.content").asText());
      assertEquals(1, warnings.size());
      assertTrue(warnings.get(0).startsWith("content|too-large|content is over 1 MiB"), warnings.get(0));
      // Not parsed: an event with the parsed object would have been dropped, not redacted.
      assertFalse(log(call).has("tenavu.truncated"));
    }
  }

  @Test
  @DisplayName("Two megabytes: a repeatable stream is not parsed either, and is put back")
  void twoMegabytesOfStream() {
    byte[] bytes = ("{\"note\":\"" + "x".repeat(2 * 1024 * 1024) + "\"}").getBytes(StandardCharsets.UTF_8);
    Cursor cursor = new Cursor(bytes);
    CursorStreamProvider provider = new CursorStreamProvider() {
      @Override
      public CursorStream openCursor() {
        return new Cursor(bytes);
      }

      @Override
      public void close() {
      }

      @Override
      public void releaseResources() {
      }

      @Override
      public boolean isClosed() {
        return false;
      }
    };
    for (Object value : new Object[] {cursor, provider}) {
      Call call = new Call();
      call.content = source(value, "text/plain");
      warnings.clear();
      assertEquals("[REDACTED]", log(call).get("tenavu.content").asText());
      assertEquals(1, warnings.size());
      assertTrue(warnings.get(0).startsWith("content|too-large|content is over 1 MiB"), warnings.get(0));
    }
    assertEquals(0, cursor.getPosition());
  }

  @Test
  @DisplayName("Two megabytes: exactly 1 MiB is still parsed")
  void oneMebibyteIsParsed() {
    Call call = new Call();
    String start = "{\"note\":\"";
    call.content = json(start + "x".repeat(ContentReader.MAX_INPUT_BYTES - start.length() - 2) + "\"}");
    JsonNode event = log(call);
    // Parsed, then too long for the event: dropped rather than redacted.
    assertFalse(event.has("tenavu.content"));
    assertTrue(event.get("tenavu.truncated").asBoolean());
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Non-repeatable stream: not read")
  void nonRepeatableStreamIsLeftAlone() throws IOException {
    byte[] bytes = "{\"orderId\":\"A-1\"}".getBytes(StandardCharsets.UTF_8);
    InputStream stream = new ByteArrayInputStream(bytes);
    Call call = new Call();
    call.content = source(stream, "application/json");
    assertEquals("[REDACTED]", log(call).get("tenavu.content").asText());
    assertEquals(bytes.length, stream.available());
    assertTrue(warnings.get(0).startsWith("content|non-repeatable|"));
  }

  @Test
  @DisplayName("Message untouched: a cursor is put back where it was")
  void cursorIsPutBack() {
    byte[] bytes = "{\"orderId\":\"A-1\"}".getBytes(StandardCharsets.UTF_8);
    Cursor cursor = new Cursor(bytes);
    Call call = new Call();
    call.content = source(cursor, "application/vnd.acme+json");
    assertEquals("A-1", log(call).get("tenavu.content").get("orderId").asText());
    assertEquals(0, cursor.getPosition());
  }

  @Test
  @DisplayName("JSON and Java values, XML content, No content: the media type decides")
  void mediaTypeDecides() {
    Call call = new Call();
    call.content = source("{\"orderId\":\"synthetic\"}", "text/plain");
    assertEquals("{\"orderId\":\"synthetic\"}", log(call).get("tenavu.content").asText());
    // A secret held as text in text content is replaced as well (contract section 2).
    call.content = source("{\"password\":\"synthetic\"}", "text/plain");
    assertEquals("{\"[REDACTED]}", log(call).get("tenavu.content").asText());
    for (String type : List.of("text/xml", "application/xml", "application/csv", "*/*")) {
      call.content = source("<a/>", type);
      assertEquals("[REDACTED]", log(call).get("tenavu.content").asText(), type);
    }
    // text/json is JSON, as the File connector types a .json file: masked by structure.
    call.content = source("{\"orderId\":\"A-1\",\"password\":\"synthetic\"}", "text/json");
    assertEquals("{\"orderId\":\"A-1\"}", log(call).get("tenavu.content").toString());
    for (ContentReader.Source absent : new ContentReader.Source[] {null, source(null, "*/*"), json(""),
        source("", "text/plain"), source("", "application/java")}) {
      call.content = absent;
      assertFalse(log(call).has("tenavu.content"), String.valueOf(absent));
    }
  }

  @Test
  @DisplayName("Unreadable content: attributes that cannot be read do not fail the call")
  void unreadableAttributes() {
    Call call = new Call();
    call.attributes = new LinkedHashMap<>() {
      private static final long serialVersionUID = 1L;

      @Override
      public java.util.Set<Map.Entry<String, Object>> entrySet() {
        throw new IllegalStateException("cannot read " + PAN);
      }
    };
    assertEquals("synthetic message", log(call).get("body").asText());
    assertEquals(1, warnings.size());
    assertFalse(everythingLogged().contains(PAN));
  }

  @Test
  @DisplayName("Masking the event: at most 50 paths")
  void atMostFiftyPaths() {
    Call call = new Call();
    call.message = EMAIL;
    call.content = json("{" + java.util.stream.IntStream.range(0, 60)
        .mapToObj(i -> "\"f" + i + "\":\"" + EMAIL + "\"").collect(Collectors.joining(",")) + "}");
    JsonNode paths = log(call).get("tenavu.masked_fields");
    assertEquals(50, paths.size());
    assertEquals("body", paths.get(0).asText());
  }

  /** One event of the scope around an outbound call. */
  private JsonNode logScope(String tracePoint, LogEvent.Call call, Map<String, Object> attributes) {
    LogEvent.Context context = new LogEvent.Context("orders-api", "1.2.3", "test", "correlation-1",
        "orders-flow", false);
    LogEvent.Fields fields = new LogEvent.Fields("synthetic message", null, tracePoint, null, null, null, null,
        attributes, call);
    line = new LogEvent(POLICY, sink).line(context, Severity.INFO, fields, NOW);
    return EventSchema.valid(line);
  }

  @Test
  @DisplayName("Caller sends the same keys")
  void callerSendsTheScopesKeys() {
    Map<String, Object> attributes = map("tenavu.duration_ms", 999999, "error.type", "APP:OTHER");
    JsonNode before = logScope("client.start", new LogEvent.Call(null, null), attributes);
    assertFalse(before.has("tenavu.duration_ms"));
    assertFalse(before.has("error.type"));
    JsonNode after = logScope("client.end", new LogEvent.Call(12L, "FILE:ILLEGAL_PATH"), attributes);
    assertEquals(12, after.get("tenavu.duration_ms").intValue());
    assertTrue(after.get("tenavu.duration_ms").isIntegralNumber());
    assertEquals("FILE:ILLEGAL_PATH", after.get("error.type").asText());
    assertTrue(warnings.stream().anyMatch(warning -> warning.startsWith("attributes|reserved|")), warnings.toString());
    assertTrue(warnings.stream().anyMatch(warning -> warning.startsWith("attributes|scope|")), warnings.toString());
  }

  @Test
  @DisplayName("Caller's error type on success")
  void callersErrorTypeOnSuccess() {
    for (String tracePoint : List.of("client.start", "client.end")) {
      Long duration = tracePoint.equals("client.end") ? 0L : null;
      JsonNode event = logScope(tracePoint, new LogEvent.Call(duration, null), map("error.type", "APP:OTHER"));
      assertFalse(event.has("error.type"), tracePoint);
    }
  }

  @Test
  @DisplayName("Failed call: an error type the schema rejects is left out")
  void rejectedErrorType() {
    JsonNode event = logScope("client.end", new LogEvent.Call(1L, "app:lower"), null);
    assertFalse(event.has("error.type"));
    assertEquals(1, event.get("tenavu.duration_ms").intValue());
  }

  @Test
  @DisplayName("Duration: the size limit never drops it")
  void durationSurvivesTheSizeLimit() {
    JsonNode event = logScope("client.end", new LogEvent.Call(7L, null), map("com.acme.note", "x".repeat(9000)));
    assertTrue(event.get("tenavu.truncated").asBoolean());
    assertEquals(7, event.get("tenavu.duration_ms").intValue());
  }

  /** The smallest repeatable cursor: what the runtime hands over for a repeatable stream. */
  private static final class Cursor extends CursorStream {

    private final byte[] bytes;
    private int position;

    private Cursor(byte[] bytes) {
      this.bytes = bytes;
    }

    @Override
    public int read() {
      return position < bytes.length ? bytes[position++] & 0xFF : -1;
    }

    @Override
    public long getPosition() {
      return position;
    }

    @Override
    public void seek(long to) {
      position = (int) to;
    }

    @Override
    public void release() {
      // Nothing to release.
    }

    @Override
    public boolean isReleased() {
      return false;
    }

    @Override
    public CursorProvider<?> getProvider() {
      return null;
    }
  }
  // business-trail: the key and the layer on the event

  /** One event of the operation at {@code eventId}: the key taken or found, then the event. */
  private JsonNode trailed(BusinessKeys keys, String eventId, String tracePoint, Object businessKey,
      String apiLayer, Map<String, Object> attributes) {
    ContentReader.Source given = businessKey == null ? null : source(businessKey, "application/java");
    TracePointFields.Trail trail = new TracePointFields(new ContextReader())
        .trail(eventId, tracePoint, given, null, true, keys, POLICY, sink);
    LogEvent.Context context = new LogEvent.Context("orders-api", "1.2.3", "test", "correlation-1",
        "orders-flow", false, apiLayer, trail);
    LogEvent.Fields fields = new LogEvent.Fields("synthetic message", null, tracePoint, null, null, null, null,
        attributes);
    line = new LogEvent(POLICY, sink).line(context, Severity.INFO, fields, NOW);
    return EventSchema.valid(line);
  }

  @Test
  @DisplayName("No layer")
  void noLayer() {
    // Settings gives null for an absent and for an empty property (SettingsTest).
    assertFalse(trailed(new BusinessKeys(), "e", "internal", null, null, null).has("tenavu.api.layer"));
    assertEquals("system",
        trailed(new BusinessKeys(), "e", "internal", null, "system", null).get("tenavu.api.layer").asText());
    // An attribute of the application's own is left out, at every point.
    JsonNode event = trailed(new BusinessKeys(), "e", "internal", null, null,
        map("tenavu.api.layer", "system", "tenavu.business.key", "ORD-9"));
    assertFalse(event.has("tenavu.api.layer"));
    assertFalse(event.has("tenavu.business.key"));
  }

  @Test
  @DisplayName("Card number")
  void cardNumberAsBusinessKey() {
    BusinessKeys keys = new BusinessKeys();
    JsonNode start = trailed(keys, "e", "server.start", PAN, null, null);
    assertFalse(start.has("tenavu.business.key"));
    assertEquals(List.of("tenavu.business.key"), texts(start.get("tenavu.masked_fields")));
    assertFalse(everythingLogged().contains(PAN.substring(PAN.length() - 4) + "\""), line);
    assertFalse(everythingLogged().contains(PAN));
    assertEquals(0, keys.size());
    JsonNode later = trailed(keys, "e", "internal", null, null, null);
    assertFalse(later.has("tenavu.business.key"));
    assertFalse(later.has("tenavu.masked_fields"));
    // An e-mail address is masked by a detector, so it is no key either.
    assertFalse(trailed(keys, "f", "consumer.start", EMAIL, null, null).has("tenavu.business.key"));
    assertFalse(everythingLogged().contains(EMAIL));
  }

  @Test
  @DisplayName("Unusable key")
  void unusableBusinessKey() {
    for (Object key : new Object[] {Map.of("id", "secret-value"), "k".repeat(129), 1.5, "  "}) {
      warnings.clear();
      JsonNode event = trailed(new BusinessKeys(), "e", "server.start", key, null, null);
      assertFalse(event.has("tenavu.business.key"), line);
      assertFalse(event.has("tenavu.masked_fields"), line);
      assertEquals(1, warnings.size(), warnings.toString());
      assertTrue(warnings.get(0).startsWith("businessKey|"), warnings.get(0));
      assertFalse(warnings.get(0).contains("secret-value") || warnings.get(0).contains("kkk"), warnings.get(0));
    }
  }

  @Test
  @DisplayName("Given too late")
  void businessKeyGivenTooLate() {
    BusinessKeys keys = new BusinessKeys();
    for (String point : new String[] {"internal", "server.end", "error", null}) {
      warnings.clear();
      assertFalse(trailed(keys, "e", point, "ORD-1", null, null).has("tenavu.business.key"), point);
      assertEquals(1, warnings.size(), warnings.toString());
      assertTrue(warnings.get(0).contains("server.start and consumer.start"), warnings.get(0));
      assertFalse(warnings.get(0).contains("ORD-1"));
    }
    assertFalse(trailed(keys, "e", "internal", null, null, null).has("tenavu.business.key"));
    assertEquals("ORD-1",
        trailed(keys, "e", "server.start", "ORD-1", null, null).get("tenavu.business.key").asText());
    assertEquals("ORD-1", trailed(keys, "e", "internal", null, null, null).get("tenavu.business.key").asText());
  }

  // execution-summary

  private JsonNode end(Map<String, Object> summary, Call call, DataPolicy policy) {
    LogEvent.Context context = new LogEvent.Context("orders-api", "1.2.3", "test", "correlation-1",
        "orders-flow", call.payloadEnabled);
    LogEvent.Fields fields = new LogEvent.Fields(call.message, call.eventName, "server.end",
        call.processStage, call.outcome, call.content, call.payload, call.attributes).with(summary);
    line = new LogEvent(policy, sink).line(context, call.severity, fields, NOW);
    return EventSchema.valid(line);
  }

  private static Map<String, Object> entry(String peer, int number, String errorType) {
    Map<String, Object> entry = map("tenavu.connector", "http", "tenavu.duration_ms", 12L,
        "http.response.status_code", 201, "code.file.path", "orders.xml", "code.line.number", number);
    if (peer != null) {
      entry.put("server.service.name", peer);
    }
    if (errorType != null) {
      entry.put("error.type", errorType);
    }
    return entry;
  }

  @Test
  @DisplayName("Large content")
  void largeContentKeepsTheSummary() {
    Call call = new Call();
    call.content = json("{\"note\":\"" + "a b ".repeat(3000) + "\"}");
    Map<String, Object> summary = map("stages", List.of("received"), "calls", List.of(entry("payments", 3, null)));
    JsonNode event = end(summary, call, POLICY);
    assertFalse(event.has("tenavu.content"), line);
    assertTrue(event.get("tenavu.truncated").asBoolean(), line);
    assertEquals(List.of("received"), texts(event.get("tenavu.summary").get("stages")));
    assertEquals(1, event.get("tenavu.summary").get("calls").size());
  }

  @Test
  @DisplayName("Too many calls")
  void tooManyCalls() {
    List<Object> calls = new ArrayList<>();
    for (int i = 1; i <= 20; i++) {
      Map<String, Object> failed = entry("p".repeat(64), i, "HTTP:CONNECTIVITY");
      failed.put("code.file.path", "f".repeat(256));
      failed.put("tenavu.component.path", "c".repeat(256));
      calls.add(failed);
    }
    Map<String, Object> error = map("error.type", "HTTP:CONNECTIVITY", "code.file.path", "orders.xml",
        "code.line.number", 31);
    Map<String, Object> summary = map("stages", List.of("received"), "calls", calls, "error", error);
    JsonNode event = end(summary, new Call(), POLICY);
    assertTrue(line.getBytes(StandardCharsets.UTF_8).length <= LogEvent.MAX_BYTES, line);
    assertTrue(event.get("tenavu.truncated").asBoolean(), line);
    JsonNode written = event.get("tenavu.summary");
    assertFalse(written.has("stages"), line);
    assertEquals(1, written.get("stages_omitted").asInt());
    assertFalse(written.has("calls"), line);
    assertEquals(20, written.get("calls_omitted").asInt());
    assertEquals("orders.xml", written.get("error").get("code.file.path").asText());
    assertEquals(31, written.get("error").get("code.line.number").asInt());
  }

  @Test
  @DisplayName("Too many calls: an event still too long loses the whole summary")
  void wholeSummaryDropped() {
    Call call = new Call();
    call.message = "m ".repeat(4000);
    JsonNode event = end(map("stages", List.of("received")), call, POLICY);
    assertFalse(event.has("tenavu.summary"), line);
    assertTrue(event.get("tenavu.truncated").asBoolean(), line);
  }

  @Test
  @DisplayName("Own attribute")
  void ownSummaryAttribute() {
    Call call = new Call();
    call.attributes = map("tenavu.summary", "mine");
    for (String point : new String[] {"server.end", "internal"}) {
      call.tracePoint = point;
      assertFalse(log(call).has("tenavu.summary"), line);
    }
    // Only an end carries the connector's own.
    LogEvent.Fields internal = new LogEvent.Fields("m", null, "internal", null, null, null, null, null)
        .with(map("stages", List.of("received")));
    assertFalse(EventSchema.valid(new LogEvent(POLICY, sink).line(new LogEvent.Context("orders-api", null, "test",
        "c", "f", false), Severity.INFO, internal, NOW)).has("tenavu.summary"));
  }

  @Test
  @DisplayName("Secret in a peer name")
  void secretInAPeerName() {
    JsonNode event = end(map("calls", List.of(entry("payments " + PAN, 3, null))), new Call(), POLICY);
    assertEquals("payments ************1111",
        event.get("tenavu.summary").get("calls").get(0).get("server.service.name").asText());
    assertEquals(List.of("tenavu.summary"), texts(event.get("tenavu.masked_fields")));
    assertFalse(everythingLogged().contains(PAN));
  }

  @Test
  @DisplayName("Strict mode")
  void strictModeLeavesTheSummary(@TempDir Path directory) throws IOException {
    Files.createDirectories(directory.resolve("tenavu"));
    Files.writeString(directory.resolve("tenavu/policy.yaml"), "tenavu_policy: 1\nmode: strict\n"
        + "fields: [{name: server.service.name, class: personal}]\n");
    DataPolicy strict = DataPolicy.load(new URLClassLoader(new URL[] {directory.toUri().toURL()}, null),
        name -> Optional.empty());
    JsonNode event = end(map("calls", List.of(entry("payments-api", 31, null))), new Call(), strict);
    JsonNode call = event.get("tenavu.summary").get("calls").get(0);
    assertEquals("http", call.get("tenavu.connector").asText());
    assertEquals("payments-api", call.get("server.service.name").asText());
    assertEquals(201, call.get("http.response.status_code").asInt());
    assertEquals(31, call.get("code.line.number").asInt());
    assertFalse(event.has("tenavu.masked_fields"), line);
  }

  @Test
  @DisplayName("Large body and causes")
  void largeBodyAndCauses() {
    List<Map<String, Object>> causes = java.util.Collections.nCopies(20, map("type", "urn:tenavu:problem:a",
        "title", "t".repeat(400), "status", 500));
    ContentReader.Source problem = source(map("status", 500, "causes", causes), "application/java");
    Trace trace = new Trace("error");
    trace.problem = problem;
    trace.error = Errors.answered(Errors.of("HTTP", "INTERNAL_SERVER_ERROR", "500", null, null),
        "b".repeat(1900), "text/plain");
    JsonNode event = trace.run();
    assertFalse(event.has("tenavu.upstream.body"));
    assertFalse(event.has("tenavu.problem.causes"));
    assertEquals(20, event.get("tenavu.problem.causes_omitted").asInt());
    assertTrue(event.get("tenavu.truncated").asBoolean());
    // The body goes first: causes that fit without it stay.
    trace = new Trace("error");
    trace.problem = source(map("status", 500, "causes", causes.subList(0, 11)), "application/java");
    trace.error = Errors.answered(Errors.of("HTTP", "INTERNAL_SERVER_ERROR", "500", null, null),
        "\u00e9".repeat(2000), "text/plain");
    event = trace.run();
    assertFalse(event.has("tenavu.upstream.body"));
    assertEquals(11, event.get("tenavu.problem.causes").size());
    assertTrue(event.get("tenavu.truncated").asBoolean());
  }
}
