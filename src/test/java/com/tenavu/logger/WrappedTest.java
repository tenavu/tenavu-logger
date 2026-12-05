/*
 * The operation a scope wraps and whether it wraps several of the contract's connectors. Named
 * after the scenarios of the outbound-request-logging spec ("Several operations in one scope").
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class WrappedTest {

  private static final String SCOPE = "flow/processors/2";

  @Test
  @DisplayName("Two HTTP calls")
  void twoHttpCalls() {
    CallFields.Target target = Wrapped.find(SCOPE, List.of(
        Fakes.operation(SCOPE + "/processors/1", "http", "request"),
        Fakes.operation(SCOPE + "/processors/0", "http", "request")));
    assertTrue(target.several());
    assertEquals("http", target.connector());
    assertEquals(SCOPE + "/processors/0", target.place().path());
  }

  @Test
  @DisplayName("Call and validation")
  void callAndValidation() {
    CallFields.Target target = Wrapped.find(SCOPE, List.of(
        Fakes.operation(SCOPE + "/processors/0", "http", "request"),
        Fakes.operation(SCOPE + "/processors/1", "validation", "is-true"),
        Fakes.operation(SCOPE + "/processors/2", "tenavu-logger", "log")));
    assertFalse(target.several());
    assertEquals("request", target.operation());
  }

  @Test
  @DisplayName("Database then file")
  void databaseThenFile() {
    CallFields.Target target = Wrapped.find(SCOPE, List.of(
        Fakes.operation(SCOPE + "/processors/0", "db", "update"),
        Fakes.operation(SCOPE + "/processors/1", "file", "write")));
    assertTrue(target.several());
    assertEquals("db", target.connector());
    assertEquals("update", target.operation());
  }

  @Test
  @DisplayName("An operation an error handler runs is not another call")
  void errorHandler() {
    CallFields.Target target = Wrapped.find(SCOPE, List.of(
        Fakes.operation(SCOPE + "/processors/0", "http", "request"),
        Fakes.operation(SCOPE + "/errorHandler/0/processors/0", "http", "request"),
        Fakes.operation("flow/processors/3", "db", "insert")));
    assertFalse(target.several());
  }

  @Test
  @DisplayName("A publish")
  void publish() {
    CallFields.Target target = Wrapped.find(SCOPE, List.of(Fakes.operation(SCOPE + "/processors/0", "jms", "publish")));
    assertTrue(target.publish());
    assertEquals(AttributesRule.HTTP_ONLY, target.rule());
  }
}
