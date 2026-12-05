/*
 * Which flows can log their own start, from the components of a configuration: what the walk
 * follows and what counts as able because it cannot be read.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FlowModelTest {

  private static FlowModel.Node log(String container, String tracePoint) {
    return new FlowModel.Node(container, "tenavu-logger", "log",
        tracePoint == null ? Map.of() : Map.of("tracePoint", tracePoint), null);
  }

  private static FlowModel.Node ref(String container, String target) {
    return new FlowModel.Node(container, "mule", "flow-ref", Map.of("name", target), null);
  }

  private static FlowModel.Node flow(String container, String xml) {
    return new FlowModel.Node(container, "mule", "flow", Map.of(), xml);
  }

  @Test
  @DisplayName("Start in a called flow, Expression, Business step only: what can log a start")
  void whatCanLogAStart() {
    Set<String> containers = Set.of("own", "internal", "ending", "expression", "placeholder", "dynamic", "viaRef", "private",
        "unreadable", "missing", "loop", "other");
    FlowModel model = FlowModel.of(containers, List.of(
        log("own", "consumer.start"),
        log("internal", "internal"), log("internal", null),
        log("ending", "server.end"),
        log("expression", "#[vars.point]"), log("placeholder", "${trace.point}"),
        ref("dynamic", "#[vars.flow]"),
        ref("viaRef", "private"), ref("private", "own"),
        new FlowModel.Node("unreadable", "tenavu-logger", "log-to-target", null, null),
        ref("missing", "not-in-the-configuration"),
        ref("loop", "other"), ref("other", "loop")), null);
    for (String flow : List.of("own", "expression", "placeholder", "dynamic", "viaRef", "private", "unreadable", "missing")) {
      assertTrue(model.canLogStart(flow), flow);
    }
    for (String flow : List.of("internal", "ending", "loop", "other")) {
      assertFalse(model.canLogStart(flow), flow);
    }
    assertTrue(FlowModel.UNKNOWN.canLogStart("any"));
  }

  @Test
  @DisplayName("Referenced error handlers, the default one included, and APIkit routers are followed")
  void errorHandlersAndRouters() {
    Set<String> containers = Set.of("handled", "inTry", "plain", "starts", "shared", "routed", "router");
    List<FlowModel.Node> nodes = List.of(
        flow("handled", "<flow name=\"handled\"><error-handler doc:name=\"a > b\" ref=\"shared\"/></flow>"),
        flow("inTry", "<flow name=\"inTry\"><try><error-handler><on-error ref=\"starts\" /></error-handler></try></flow>"),
        flow("plain", "<flow name=\"plain\"><flow-ref name=\"x\"/></flow>"),
        log("shared", "server.start"),
        ref("starts", "shared"),
        ref("routed", "router"),
        new FlowModel.Node("router", "apikit", "router", Map.of(), null));
    FlowModel model = FlowModel.of(containers, nodes, null);
    assertTrue(model.canLogStart("handled"));
    assertTrue(model.canLogStart("inTry"));
    assertFalse(model.canLogStart("plain"));
    assertTrue(model.routes("routed"));
    assertFalse(model.routes("plain"));
    assertTrue(FlowModel.of(containers, nodes, "shared").canLogStart("plain"));
    assertTrue(FlowModel.of(containers, List.of(flow("plain", null)), null).canLogStart("plain"));
  }
}
