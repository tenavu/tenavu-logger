/*
 * The logger of an event, without a runtime. Each test is named after a scenario of the
 * log-categories spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

class CategoriesTest {

  private final List<String> warnings = new ArrayList<>();
  private final List<String> messages = new ArrayList<>();
  private final Warnings sink = (field, rule, message) -> {
    warnings.add(field + "|" + rule);
    messages.add(message);
  };
  private final List<String> lookups = new ArrayList<>();
  /** A logger that is nothing but its name. */
  private final Categories categories = new Categories(name -> {
    lookups.add(name);
    return Fakes.proxy(Logger.class, Map.of("getName", name));
  });

  private String operation(String tracePoint, String loggerCategory) {
    return categories.operation(tracePoint, loggerCategory, sink).getName();
  }

  private String call(boolean publish, String connector, String loggerCategory) {
    return categories.call(publish, connector, loggerCategory, sink).getName();
  }

  @Test
  @DisplayName("By trace point")
  void byTracePoint() {
    assertEquals("tenavu.logger.server", operation("server.start", null));
    assertEquals("tenavu.logger.server", operation("server.end", null));
    assertEquals("tenavu.logger.consumer", operation("consumer.start", null));
    assertEquals("tenavu.logger.consumer", operation("consumer.end", null));
    assertEquals("tenavu.logger.internal", operation("internal", null));
    assertEquals("tenavu.logger.error", operation("error", null));
    assertEquals("tenavu.logger", operation(null, null));
    assertEquals("tenavu.logger.client.http", call(false, "http", null));
    assertEquals("tenavu.logger.client.anypoint-mq", call(false, "anypoint-mq", null));
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Publish")
  void publish() {
    assertEquals("tenavu.logger.producer.vm", call(true, "vm", null));
  }

  @Test
  @DisplayName("Trace point not kept")
  void tracePointNotKept() {
    for (String tracePoint : Arrays.asList("client.start", "client.end", "producer.send", "START", "server", "")) {
      assertEquals("tenavu.logger", operation(tracePoint, null), tracePoint);
    }
    // The warning about the trace point is the event's own.
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Unknown connector")
  void unknownConnector() {
    assertEquals("tenavu.logger.client", call(false, null, null));
    assertEquals("tenavu.logger.producer", call(true, null, null));
  }

  @Test
  @DisplayName("Own category")
  void ownCategory() {
    assertEquals("tenavu.logger.orders.payment", operation("internal", "orders.payment"));
    assertEquals("tenavu.logger.orders.payment", operation(null, "orders.payment"));
    assertEquals("tenavu.logger.orders.payment", call(false, "http", "orders.payment"));
    assertEquals("tenavu.logger.orders.payment", call(true, "vm", "orders.payment"));
    String longest = "a_0-".repeat(16);
    assertEquals(64, longest.length());
    assertEquals("tenavu.logger." + longest, operation("error", longest));
    assertEquals(List.of(), warnings);
  }

  @Test
  @DisplayName("Wrong category")
  void wrongCategory() {
    for (String wrong : Arrays.asList("Orders Payment", "a".repeat(65), "", ".orders", "orders.", "orders..payment",
        "orders/payment", "pedidos.ação", "orders\npayment", "#[vars.x]", "${not.resolved}")) {
      assertEquals("tenavu.logger.internal", operation("internal", wrong), wrong);
      assertEquals("tenavu.logger.client.http", call(false, "http", wrong), wrong);
    }
    assertEquals(11 * 2, warnings.size());
    assertEquals(List.of("loggerCategory|value"), warnings.stream().distinct().toList());
    assertFalse(String.join(" ", messages).contains("Orders Payment"), "the warning repeats the value");
    assertFalse(lookups.stream().anyMatch(name -> name.contains(" ")), "a refused name reached the framework");
  }

  @Test
  @DisplayName("Each logger is looked up once")
  void lookedUpOnce() {
    Logger first = categories.operation("server.start", null, sink);
    assertSame(first, categories.operation("server.end", null, sink));
    assertSame(first, categories.operation("internal", "server", sink));
    assertEquals(List.of("tenavu.logger.server"), lookups);
  }

  @Test
  @DisplayName("Debug category reserved")
  void debugCategoryReserved() {
    for (String reserved : List.of("debug", "debug.orders", "debug.a.b")) {
      assertEquals("tenavu.logger.internal", operation("internal", reserved), reserved);
      assertEquals("tenavu.logger.client.http", call(false, "http", reserved), reserved);
    }
    assertEquals(List.of("loggerCategory|reserved", "loggerCategory|reserved", "loggerCategory|reserved",
        "loggerCategory|reserved", "loggerCategory|reserved", "loggerCategory|reserved"), warnings);
    assertFalse(messages.stream().anyMatch(message -> message.contains("debug.orders")));
    // A name that only starts with the word is an ordinary one.
    assertEquals("tenavu.logger.debugger", operation("internal", "debugger"));
    assertEquals("tenavu.logger.orders.debug", operation("internal", "orders.debug"));
    assertEquals("tenavu.logger.debug", categories.debug().getName());
  }
}
