/*
 * What the XML of an operation writes, without the defaults the runtime adds: the sending parameter
 * of a call counts for the debug session only when the configuration writes it.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WrittenParametersTest {

  @Test
  @DisplayName("A body written as an element, and attributes")
  void element() {
    Map<String, String> written = FlowModel
        .written("<http:request config-ref=\"self\" method=\"POST\"><http:body>#[payload]</http:body></http:request>");
    assertEquals("#[payload]", written.get("body"));
    assertEquals("POST", written.get("method"));
  }

  @Test
  @DisplayName("A body left out is not there, whatever the default")
  void unset() {
    assertFalse(FlowModel.written("<http:request config-ref=\"self\" method=\"GET\" path=\"/x\"/>")
        .containsKey("body"));
  }

  @Test
  @DisplayName("The text is exactly what is written")
  void exact() {
    assertEquals("#[ payload ]", FlowModel.written("<http:request><http:body>#[ payload ]</http:body></http:request>")
        .get("body"));
    assertEquals(" #[payload]", FlowModel.written("<http:request><http:body> #[payload]</http:body></http:request>")
        .get("body"));
  }

  @Test
  @DisplayName("A body nested in a message, and a file content")
  void nested() {
    assertEquals("#[payload]", FlowModel.written(
        "<wsc:consume><wsc:message><wsc:body>#[payload]</wsc:body></wsc:message></wsc:consume>").get("body"));
    assertEquals("#[payload]", FlowModel.written("<file:write path=\"a\"><file:content>#[payload]</file:content>"
        + "</file:write>").get("content"));
  }

  @Test
  @DisplayName("Malformed XML fails closed and prints nothing")
  void silent() {
    java.io.PrintStream original = System.err;
    java.io.ByteArrayOutputStream captured = new java.io.ByteArrayOutputStream();
    System.setErr(new java.io.PrintStream(captured, true, java.nio.charset.StandardCharsets.UTF_8));
    try {
      assertEquals(Map.of(), FlowModel.written("<http:request><http:body>#[payload]</http:request>"));
    } finally {
      System.setErr(original);
    }
    assertEquals("", captured.toString(java.nio.charset.StandardCharsets.UTF_8));
  }

  @Test
  @DisplayName("A source that cannot be read, or that declares an entity, is empty")
  void unreadable() {
    assertEquals(Map.of(), FlowModel.written("<http:request"));
    assertEquals(Map.of(), FlowModel.written("<!DOCTYPE a [<!ENTITY b SYSTEM \"file:///etc/hosts\">]>"
        + "<http:request><http:body>&b;</http:body></http:request>"));
  }
}
