/*
 * What a flow cannot set up for the automatic flow events: more executions than the bounded maps
 * hold, a notification that cannot be read, a dropped execution, an application that stops while
 * a start is held. The notified events are fakes; the maps, the policy and the event builder are
 * real. The applications of
 * tenavu/tenavu-tests, src/it/tenavu-logger, prove the rest in a runtime.
 */
package com.tenavu.logger;

import static com.tenavu.logger.Fakes.proxy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.runtime.api.event.Event;
import org.mule.runtime.api.event.EventContext;
import org.mule.runtime.api.metadata.TypedValue;

class AutomaticFlowsTest {

  private static final DataPolicy POLICY =
      DataPolicy.load(new URLClassLoader(new URL[0], null), name -> Optional.empty());
  private static final Shared.Loaded LOADED = new Shared.Loaded(POLICY,
      Settings.of(name -> Optional.empty()), "orders", null, "test", false);

  /** The attributes of an HTTP request. */
  public static final class Request {
    private final String key;

    Request(String key) {
      this.key = key;
    }

    public String getMethod() {
      return "POST";
    }

    public String getListenerPath() {
      return "/orders";
    }

    public Map<String, String> getHeaders() {
      return Map.of("x-tenavu-business-key", key, "client_id", "client-1");
    }
  }

  private final RecordingLogger logger = new RecordingLogger(false);
  private final FlowStarts starts = new FlowStarts(System::nanoTime);
  private final BusinessKeys keys = new BusinessKeys();
  private final Executions executions = new Executions(Executions.LIMIT);

  @BeforeEach
  void forgetTheLog() {
    CapturingLogs.messages().clear();
  }

  private AutomaticFlows flows(Executions traced, FlowModel model) {
    return new AutomaticFlows(LOADED, Set.of("excluded"), () -> model, traced, starts, keys,
        new Categories(name -> logger), path -> null);
  }

  private static FlowModel nothingByHand() {
    return FlowModel.of(Set.of("orders"), List.of(), null);
  }

  /** The flow logs a start by hand somewhere, so its automatic one is held. */
  private static FlowModel holding() {
    return FlowModel.of(Set.of("orders"),
        List.of(new FlowModel.Node("orders", "tenavu-logger", "log", Map.of("tracePoint", "server.start"), null)),
        null);
  }

  private static Event event(String id, String flow, Object attributes) {
    EventContext context = proxy(EventContext.class,
        Map.of("getId", id, "getOriginatingLocation", Fakes.source(flow, "http", "listener")));
    Map<String, TypedValue<?>> variables = new HashMap<>();
    return proxy(Event.class, Map.of("getContext", context, "getCorrelationId", "c-" + id,
        "getMessage", Fakes.message("body", attributes), "getVariables", variables));
  }

  private JsonNode line(int index) {
    return EventSchema.valid(logger.messages.get(index));
  }

  @Test
  @DisplayName("Released")
  void released() {
    AutomaticFlows flows = flows(executions, nothingByHand());
    int many = FlowStarts.LIMIT + BusinessKeys.ENDED_LIMIT + 1;
    for (int i = 0; i < many; i++) {
      Event event = event("e" + i, "orders", new Request("ORD-" + i));
      flows.started("orders", event);
      flows.ended("orders", event, false);
    }
    assertEquals(List.of(), CapturingLogs.messages().stream().filter(message -> message.contains("full")).toList());
    assertEquals(0, executions.size());
    assertEquals(0, starts.size());
    assertEquals(0, keys.size());
    assertEquals(2 * many, logger.messages.size());
    JsonNode start = line(2 * many - 2);
    JsonNode end = line(2 * many - 1);
    assertEquals("server.start", start.get("tenavu.trace_point").asText());
    assertEquals("ORD-" + (many - 1), start.get("tenavu.business.key").asText());
    assertEquals("server.end", end.get("tenavu.trace_point").asText());
    assertEquals("ORD-" + (many - 1), end.get("tenavu.business.key").asText());
    assertTrue(end.has("tenavu.duration_ms"));
  }

  @Test
  @DisplayName("Writing fails")
  void writingFails() {
    AutomaticFlows flows = flows(executions, nothingByHand());
    Event unreadable = proxy(Event.class, Map.of(
        "getContext", event("a", "orders", null).getContext(),
        "getMessage", new IllegalStateException("synthetic secret"),
        "getVariables", new IllegalStateException("synthetic secret")));
    // Nothing is thrown: the listener returns and the flow goes on.
    flows.started("orders", unreadable);
    flows.ended("orders", unreadable, false);
    assertEquals(List.of(), logger.messages);
    assertEquals(0, executions.size());
    assertEquals(0, starts.size());
    List<String> warnings = CapturingLogs.messages().stream().filter(message -> message.startsWith("WARN")).toList();
    assertEquals(2, warnings.size(), warnings.toString());
    assertTrue(warnings.get(0).contains("the automatic start of the flow orders could not be written"));
    assertTrue(warnings.get(1).contains("the automatic end of the flow orders could not be written"));
    assertFalse(warnings.toString().contains("synthetic secret"));
    // An appender that fails is the logger's failure, not the flow's.
    logger.failing = true;
    Event event = event("b", "orders", new Request("ORD-1"));
    flows.started("orders", event);
    flows.ended("orders", event, false);
    // A notification with no context at all.
    flows.started("orders", proxy(Event.class, Map.of("getContext", new IllegalStateException("gone"))));
  }

  @Test
  @DisplayName("A held start keeps the time and the key of the beginning")
  void heldStart() throws InterruptedException {
    AutomaticFlows flows = flows(executions, holding());
    Event event = event("a", "orders", new Request("ORD-1"));
    flows.started("orders", event);
    assertEquals(List.of(), logger.messages);
    Thread.sleep(20);
    flows.ended("orders", event, true);
    assertEquals("Flow started", line(0).get("body").asText());
    assertEquals("ORD-1", line(0).get("tenavu.business.key").asText());
    assertEquals("client-1", line(0).get("tenavu.client.id").asText());
    assertEquals("Flow failed", line(1).get("body").asText());
    assertEquals("ERROR", line(1).get("severity_text").asText());
    assertTrue(line(0).get("timestamp").asText().compareTo(line(1).get("timestamp").asText()) < 0);
  }

  @Test
  @DisplayName("A held start is written when its execution is dropped or the application stops")
  void heldStartIsNotLost() {
    Executions two = new Executions(2);
    AutomaticFlows flows = flows(two, holding());
    flows.started("orders", event("a", "orders", new Request("ORD-A")));
    flows.started("orders", event("b", "orders", new Request("ORD-B")));
    flows.started("orders", event("c", "orders", new Request("ORD-C")));
    assertEquals(1, logger.messages.size());
    assertEquals("ORD-A", line(0).get("tenavu.business.key").asText());
    assertTrue(CapturingLogs.messages().toString().contains("the map of traced executions is full (2)"));
    two.drain();
    assertEquals(3, logger.messages.size());
    assertEquals(0, two.size());
  }

  @Test
  @DisplayName("Only the execution the flow's own source starts is traced")
  void ownSourceOnly() {
    AutomaticFlows flows = flows(executions, nothingByHand());
    // Reached by flow-ref: the event keeps the caller's source.
    flows.started("called", event("a_1", "orders", null));
    flows.started("excluded", event("b", "excluded", null));
    assertEquals(List.of(), logger.messages);
    assertEquals(0, executions.size());
    // A failed flow reached by flow-ref completes with its caller's event id.
    Event own = event("c", "orders", new Request("ORD-1"));
    flows.started("orders", own);
    flows.ended("called", own, true);
    assertEquals(1, logger.messages.size());
    assertNull(executions.get("a_1"));
    assertEquals(1, executions.size());
  }

  /** The end of an execution that answers 200 with these variables. */
  private JsonNode endWith(Map<String, Object> variables, boolean error) {
    logger.messages.clear();
    AutomaticFlows flows = flows(executions, nothingByHand());
    Event started = event("v", "orders", new Request("ORD-1"));
    flows.started("orders", started);
    Map<String, TypedValue<?>> typed = new HashMap<>();
    variables.forEach((name, value) -> typed.put(name, TypedValue.of(value)));
    flows.ended("orders", proxy(Event.class, Map.of("getContext", started.getContext(), "getCorrelationId", "c",
        "getMessage", Fakes.message("body", null), "getVariables", typed)), error);
    return line(logger.messages.size() - 1);
  }

  @Test
  @DisplayName("Partial")
  void partial() {
    JsonNode end = endWith(Map.of("httpStatus", 200, "tenavuOutcome", "partial", "tenavuFailedStatuses",
        List.of(500)), false);
    assertEquals("server.end", end.get("tenavu.trace_point").asText());
    assertEquals("partial", end.get("tenavu.outcome").asText());
    assertEquals("technical", end.get("tenavu.outcome_category").asText());
  }

  @Test
  @DisplayName("Error left the flow")
  void errorLeftTheFlow() {
    JsonNode end = endWith(Map.of("tenavuOutcome", "partial"), true);
    assertEquals("failure", end.get("tenavu.outcome").asText());
  }

  @Test
  @DisplayName("Another value")
  void anotherValue() {
    JsonNode end = endWith(Map.of("httpStatus", 200, "tenavuOutcome", "done"), false);
    assertEquals("success", end.get("tenavu.outcome").asText());
    List<String> warnings = CapturingLogs.messages().stream().filter(message -> message.startsWith("WARN")).toList();
    assertEquals(1, warnings.size(), warnings.toString());
    assertTrue(warnings.get(0).contains("tenavuOutcome"));
    assertFalse(warnings.get(0).contains("done"));
  }

  @Test
  @DisplayName("Request and answer")
  void requestAndAnswer() {
    JsonNode end = endWith(Map.of("httpStatus", 201), false);
    assertEquals("Flow started", line(0).get("body").asText());
    assertEquals("POST", line(0).get("http.request.method").asText());
    assertEquals("/orders", line(0).get("http.route").asText());
    assertEquals("client-1", line(0).get("tenavu.client.id").asText());
    assertEquals("Flow finished", end.get("body").asText());
    assertTrue(end.has("tenavu.duration_ms"));
  }

  @Test
  @DisplayName("No status")
  void noStatus() {
    assertFalse(endWith(Map.of(), false).has("http.response.status_code"));
    assertFalse(endWith(Map.of(), true).has("http.response.status_code"));
    assertFalse(endWith(Map.of("tenavuErrorStatus", 404), false).has("http.response.status_code"));
    assertFalse(endWith(Map.of("tenavuErrorStatus", "soon"), true).has("http.response.status_code"));
  }

  @Test
  @DisplayName("Error propagated")
  void errorPropagated() {
    JsonNode end = endWith(Map.of(), true);
    assertEquals(2, logger.messages.size());
    assertEquals("ERROR", end.get("severity_text").asText());
    assertTrue(end.has("tenavu.duration_ms"));
    assertEquals("failure", end.get("tenavu.outcome").asText());
    assertEquals("technical", end.get("tenavu.outcome_category").asText());
  }

  @Test
  @DisplayName("Status of a handled error")
  void statusOfAHandledError() {
    JsonNode end = endWith(Map.of("httpStatus", 201, "tenavuErrorStatus", 404), true);
    assertEquals(2, logger.messages.size());
    assertEquals("ERROR", end.get("severity_text").asText());
    assertEquals(404, end.get("http.response.status_code").asInt());
    assertEquals("not_found", end.get("tenavu.outcome").asText());
    assertEquals("business", end.get("tenavu.outcome_category").asText());
  }

  @Test
  @DisplayName("Handled in a called flow")
  void handledInACalledFlow() {
    JsonNode end = endWith(Map.of("tenavuErrorStatus", 409), true);
    assertEquals(409, end.get("http.response.status_code").asInt());
    assertEquals("business", end.get("tenavu.outcome_category").asText());
  }

  @Test
  @DisplayName("No error left")
  void noErrorLeft() {
    JsonNode end = endWith(Map.of("httpStatus", 200, "tenavuErrorStatus", 404), false);
    assertEquals(200, end.get("http.response.status_code").asInt());
    assertEquals("success", end.get("tenavu.outcome").asText());
  }

  @Test
  @DisplayName("Unusable value")
  void unusableValue() {
    JsonNode end = endWith(Map.of("httpStatus", 503, "tenavuErrorStatus", "soon"), true);
    assertEquals(503, end.get("http.response.status_code").asInt());
    assertEquals("technical", end.get("tenavu.outcome_category").asText());
    List<String> warnings = CapturingLogs.messages().stream().filter(message -> message.startsWith("WARN")).toList();
    assertEquals(1, warnings.size(), warnings.toString());
    assertTrue(warnings.get(0).contains("tenavuErrorStatus"));
    assertFalse(warnings.get(0).contains("soon"));
  }
}
