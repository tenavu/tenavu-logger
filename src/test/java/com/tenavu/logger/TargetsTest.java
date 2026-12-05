/*
 * The target of each scope, found once: the extension model is read at the first execution only,
 * a scope around several operations is warned about once, and a failure leaves the behaviour
 * before the attributes rule. Named after the scenarios of the outbound-request-logging spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.runtime.api.component.location.ComponentLocation;
import org.mule.runtime.api.meta.model.ExtensionModel;

class TargetsTest {

  private final List<String> warnings = new ArrayList<>();
  private final Warnings sink = (field, rule, message) -> warnings.add(field + "|" + rule + "|" + message);
  private final AtomicInteger reads = new AtomicInteger();
  private final List<ExtensionModel> runtime = List.of(Models.extension("http", List.of(),
      List.of(Models.operation("request", Models.of("org.mule.extension.http.api.HttpResponseAttributes")))));

  private Targets targets(List<ComponentLocation> locations) {
    return new Targets(() -> locations, () -> {
      reads.incrementAndGet();
      return runtime;
    });
  }

  @Test
  @DisplayName("Model read once")
  void modelReadOnce() {
    Targets targets = targets(List.of(Fakes.operation("flow/processors/0/processors/0", "http", "request")));
    for (int i = 0; i < 3; i++) {
      CallFields.Target target = targets.of("flow/processors/0", sink);
      assertEquals("http", target.connector());
      assertEquals("request", target.operation());
      assertEquals(AttributesRule.Kind.CLASS, target.rule().kind());
    }
    assertEquals(1, reads.get());
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Two HTTP calls: one warning names log-request")
  void twoHttpCalls() {
    Targets targets = targets(List.of(Fakes.operation("flow/processors/0/processors/0", "http", "request"),
        Fakes.operation("flow/processors/0/processors/1", "http", "request")));
    for (int i = 0; i < 3; i++) {
      assertTrue(targets.of("flow/processors/0", sink).several());
    }
    assertEquals(1, warnings.size(), warnings.toString());
    assertTrue(warnings.get(0).contains("log-request"), warnings.get(0));
  }

  @Test
  @DisplayName("Call and validation: no warning")
  void callAndValidation() {
    Targets targets = targets(List.of(Fakes.operation("flow/processors/0/processors/0", "http", "request"),
        Fakes.operation("flow/processors/0/processors/1", "validation", "is-true")));
    assertFalse(targets.of("flow/processors/0", sink).several());
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Model not readable: the target stays, with the rule before this change")
  void modelNotReadable() {
    Targets targets = new Targets(() -> List.of(Fakes.operation("flow/processors/0/processors/0", "file", "read")),
        () -> {
          throw new IllegalStateException("no extension manager");
        });
    CallFields.Target target = targets.of("flow/processors/0", sink);
    assertEquals("file", target.connector());
    assertEquals(AttributesRule.HTTP_ONLY, target.rule());
  }

  @Test
  @DisplayName("Locations not readable: no target")
  void locationsNotReadable() {
    Targets targets = new Targets(() -> {
      throw new IllegalStateException("no locator");
    }, () -> runtime);
    assertEquals(CallFields.Target.NONE, targets.of("flow/processors/0", sink));
    assertFalse(reads.get() > 0);
  }
}
