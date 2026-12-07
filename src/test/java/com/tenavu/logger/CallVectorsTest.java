/*
 * The contract's call vectors (vectors/trace-points/call-fields.json), from the pinned commit:
 * each case's call becomes stub attributes, a result and an error of the connector, runs through
 * CallFields and the event builder the scope uses, and the fields per connector of the event are
 * compared with the case's. The line must hold nothing the call never writes.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.xml.namespace.QName;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.runtime.extension.api.runtime.operation.Result;
import org.mule.soap.api.exception.SoapFaultException;

class CallVectorsTest {

  private static final Path FILE = Path.of("src/test/resources/contract/vectors/trace-points/call-fields.json");
  private static final ObjectMapper JSON = new ObjectMapper();
  /** The fields per connector of contract section 1, and exception.message for the error point. */
  private static final Set<String> COMPARED = Set.of("http.response.status_code", "rpc.system.name",
      "rpc.status_code", "tenavu.soap.fault.subcode", "db.operation.name", "db.response.status_code",
      "tenavu.db.vendor_code", "tenavu.db.affected_rows", "messaging.system.name", "messaging.destination.name",
      "messaging.message.id", "tenavu.messaging.redelivered", "tenavu.messaging.delivery_count", "file.size",
      "exception.message");

  @Test
  @DisplayName("Every case of the contract's call vectors")
  void vectors() throws IOException {
    JsonNode file = JSON.readTree(FILE.toFile());
    List<String> failures = new ArrayList<>();
    int executed = 0;
    for (JsonNode vector : file.get("cases")) {
      assertEquals("call", vector.get("rule").asText(), vector.get("id").asText());
      try {
        run(vector.get("input").get("call"), vector.get("expected").get("fields"));
      } catch (AssertionError | RuntimeException e) {
        failures.add(vector.get("id").asText() + ": " + e.getMessage());
      }
      executed++;
    }
    assertEquals(List.of(), failures);
    assertTrue(executed > 0);
  }

  private static void run(JsonNode call, JsonNode expected) {
    String tracePoint = call.get("trace_point").asText();
    JsonNode error = call.get("error");
    List<String> warnings = new ArrayList<>();
    String line;
    if (tracePoint.equals("error")) {
      Trace trace = new Trace("error").at(Severity.ERROR);
      trace.error = muleError(error, text(error, "description"));
      trace.run();
      line = trace.line;
      warnings.addAll(trace.warnings);
    } else {
      line = scopeLine(call, tracePoint, error, warnings);
    }
    JsonNode event = EventSchema.valid(line);
    ObjectNode actual = JSON.createObjectNode();
    event.fields().forEachRemaining(entry -> {
      if (COMPARED.contains(entry.getKey())) {
        actual.set(entry.getKey(), entry.getValue());
      }
    });
    assertEquals(expected, actual, line);
    for (String secret : neverWritten(call)) {
      assertTrue(!line.contains(secret), "the line holds " + secret + ": " + line);
    }
    assertEquals(List.of(), warnings);
  }

  /** The event the scope writes for that call, through CallFields and the event builder. */
  private static String scopeLine(JsonNode call, String tracePoint, JsonNode error, List<String> warnings) {
    Warnings sink = (field, rule, message) -> warnings.add(field + "|" + rule + "|" + message);
    String connector = call.get("connector").asText();
    String operation = call.get("operation").asText();
    Object attributes = attributes(connector, call.get("attributes"));
    boolean own = call.has("attributes_own") && call.get("attributes_own").asBoolean();
    // The rule the runtime's model gives the operation; attributes that are not the call's own are
    // those the message held before it, the same object.
    AttributesRule rule = declared(connector, operation);
    // A void operation's stale attributes are rejected by its rule alone: another object before it.
    Object before = own || rule.equals(AttributesRule.NEVER) ? new Object() : attributes;
    boolean publish = tracePoint.equals(TracePoints.PRODUCER_SEND);
    CallFields.Target target = new CallFields.Target(connector, operation, null, publish, rule, false);
    CallFields fields = new CallFields(new ContextReader());
    Object output = call.has("result") ? new Attributes.StatementResult(call.get("result").get("affected_rows").asInt())
        : null;
    Result<Object, Object> result = Fakes.result(output, attributes);
    TracePointFields.Derived derived;
    String errorType = null;
    Severity severity = Severity.INFO;
    if (tracePoint.equals(TracePoints.CLIENT_START)) {
      derived = fields.start(target, null, TracePointFields.Held.NONE);
    } else if (error != null) {
      errorType = error.get("type").asText();
      severity = Severity.ERROR;
      derived = fields.failed(target, null, error(error), sink);
    } else {
      derived = fields.end(target, null, publish ? null : result, severity, List.of(), sink, before);
    }
    LogEvent.Context context = new LogEvent.Context("orders-api", "1.2.3", "test", "correlation-1",
        "orders-flow", false);
    Long duration = tracePoint.equals(TracePoints.CLIENT_START) ? null : 5L;
    LogEvent.Fields event = new LogEvent.Fields("synthetic message", null, tracePoint, null, null, null, null, null,
        new LogEvent.Call(duration, errorType), derived);
    return new LogEvent(Trace.POLICY, sink).build(context, severity, event, Instant.parse("2026-12-05T10:15:30Z"))
        .json();
  }

  /** The declared output attributes type of each operation, as CE 4.9.0's model gives it (SW-335). */
  private static AttributesRule declared(String connector, String operation) {
    return switch (connector + ":" + operation) {
      case "http:request" -> new AttributesRule(AttributesRule.Kind.CLASS, Attributes.Response.class.getName());
      case "wsc:consume" -> new AttributesRule(AttributesRule.Kind.CLASS, Attributes.Soap.class.getName());
      case "jms:consume" -> AttributesRule.IDENTITY;
      case "file:read", "sftp:read" ->
          new AttributesRule(AttributesRule.Kind.CLASS, Attributes.FileAttributes.class.getName());
      // Every db operation, file and sftp write, jms publish: void.
      default -> AttributesRule.NEVER;
    };
  }

  /** The connector's attributes object for what the case names; null for none. */
  private static Object attributes(String connector, JsonNode attributes) {
    if (attributes == null) {
      return null;
    }
    if (attributes.has("transport_status_code")) {
      return new Attributes.Soap(attributes.get("transport_status_code").asText());
    }
    if (attributes.has("message_id") || attributes.has("user_properties")) {
      Map<String, Object> user = new LinkedHashMap<>();
      if (attributes.has("user_properties")) {
        attributes.get("user_properties").fields().forEachRemaining(e -> user.put(e.getKey(), e.getValue().asText()));
      }
      return new Attributes.Jms(text(attributes, "destination"), text(attributes, "message_id"),
          attributes.has("redelivered") ? attributes.get("redelivered").asBoolean() : null,
          attributes.has("delivery_count") ? attributes.get("delivery_count").asInt() : null, user);
    }
    if (attributes.has("status_code")) {
      return new Attributes.Response(attributes.get("status_code").asInt());
    }
    if (attributes.has("size")) {
      return (connector.equals("file") ? new Attributes.LocalFile(attributes.get("size").asLong(), text(attributes, "path"))
          : new Attributes.File(attributes.get("size").asLong(), text(attributes, "path")));
    }
    throw new AssertionError("no fake for the attributes " + attributes);
  }

  /** The error as the connector raises it: a typed failure whose causes hold what the case names. */
  private static Throwable error(JsonNode error) {
    Throwable cause = null;
    if (error.has("response_status")) {
      cause = new Fakes.FailedResponse(text(error, "description"),
          new Attributes.Response(error.get("response_status").asInt()));
    } else if (error.has("sql_state")) {
      cause = new SQLException(text(error, "description"), text(error, "sql_state"),
          error.has("vendor_code") ? error.get("vendor_code").asInt() : 0);
    } else if (error.has("fault_code")) {
      cause = new SoapFaultException(QName.valueOf(text(error, "fault_code")),
          error.has("fault_subcode") ? QName.valueOf(text(error, "fault_subcode")) : null,
          text(error, "fault_reason"), text(error, "fault_detail"));
    }
    return new IllegalStateException(text(error, "description"), cause);
  }

  /** What a call carries that its fields never do (the contract's check.py, never_written). */
  private static List<String> neverWritten(JsonNode call) {
    List<String> values = new ArrayList<>();
    JsonNode error = call.get("error");
    JsonNode attributes = call.get("attributes");
    values.add(text(call, "statement"));
    if (error != null) {
      values.add(text(error, "fault_reason"));
      values.add(text(error, "fault_detail"));
      if (repeatsData(error)) {
        values.add(text(error, "description"));
      }
    }
    if (attributes != null) {
      values.add(text(attributes, "path"));
      if (attributes.has("user_properties")) {
        attributes.get("user_properties").forEach(value -> values.add(value.asText()));
      }
    }
    return values.stream().filter(value -> value != null && !value.isEmpty()).toList();
  }

  /** The Mule error the vector names: its SQLException, its children and what a retry gave up on. */
  private static org.mule.runtime.api.message.Error muleError(JsonNode error, String description) {
    String[] type = error.get("type").asText().split(":", 2);
    Throwable cause = error.has("sql_state") ? error(error).getCause() : null;
    org.mule.runtime.api.message.Error built =
        Errors.of(type[0], type[1], description, null, cause, nested(error, "children"));
    return error.has("suppressed") ? Errors.suppressing(built, nested(error, "suppressed")) : built;
  }

  private static List<org.mule.runtime.api.message.Error> nested(JsonNode error, String key) {
    List<org.mule.runtime.api.message.Error> out = new ArrayList<>();
    if (error.has(key)) {
      for (JsonNode one : error.get(key)) {
        out.add(muleError(one, "nested " + one.get("type").asText()));
      }
    }
    return out;
  }

  /** An error that repeats data (the contract's check.py, repeats_data). */
  private static boolean repeatsData(JsonNode error) {
    String type = text(error, "type");
    if (type.startsWith("DB:") || type.equals("WSC:SOAP_FAULT") || error.has("sql_state")) {
      return true;
    }
    for (String key : List.of("suppressed", "children")) {
      if (error.has(key)) {
        for (JsonNode one : error.get(key)) {
          if (repeatsData(one)) {
            return true;
          }
        }
      }
    }
    return false;
  }

  private static String text(JsonNode node, String key) {
    return node.has(key) ? node.get(key).asText() : null;
  }
}
