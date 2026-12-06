/* Input forms, masked paths, failing closed, caller data and concurrency. */
package com.tenavu.logger.internal.policy;

import static com.tenavu.logger.internal.policy.Fixture.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EngineInputTest {

  @TempDir
  Path root;

  private DataPolicy policy;

  @BeforeEach
  void load() {
    policy = new Fixture(root).load();
  }

  @Test
  @DisplayName("Same data, both forms")
  void sameDataInBothForms() {
    Masked text = policy.maskJson(Section.CONTENT,
        "{\"id\": 7, \"amount\": 1.50, \"customer\": {\"password\": \"s3cret\", \"tags\": [true, null]}}");
    Masked maps = policy.mask(Section.CONTENT, map("id", 7, "amount", new BigDecimal("1.50"),
        "customer", map("password", "s3cret", "tags", java.util.Arrays.asList(true, null))));

    assertEquals(maps, text);
    assertEquals(List.of("content.customer.password"), text.paths());
    assertFalse(text.value().toString().contains("s3cret"));
    assertTrue(text.value().toString().contains("amount=1.50"), "trailing zeros are kept");
  }

  @Test
  @DisplayName("Number that cannot be read exactly")
  void numberThatCannotBeReadExactly() {
    Masked masked = policy.mask(Section.CONTENT, map("long", 0.1234567890123456d, "exact", 0.25d,
        "nan", Double.NaN, "huge", new BigDecimal("1e999999999"), "float", 1.5f));

    assertEquals(map("long", "[REDACTED]", "exact", new BigDecimal("0.25"), "nan", "[REDACTED]",
        "huge", "[REDACTED]", "float", new BigDecimal("1.5")), masked.value());
    assertEquals(List.of("content.long", "content.nan", "content.huge"), masked.paths());
    // The same digits held as text or as a decimal are exact.
    assertEquals(new BigDecimal("0.1234567890123456789"),
        policy.maskJson(Section.CONTENT, "0.1234567890123456789").value());
  }

  @Test
  @DisplayName("More than 50 paths")
  void moreThan50Paths() {
    Map<String, Object> input = new LinkedHashMap<>();
    for (int i = 0; i < 60; i++) {
      input.put("f" + i, "user" + i + "@example.com");
    }

    Masked masked = policy.mask(Section.CONTENT, input);

    assertTrue(((Map<?, ?>) masked.value()).values().stream().allMatch("[REDACTED]"::equals));
    assertEquals(60, ((Map<?, ?>) masked.value()).size());
    assertEquals(50, masked.paths().size());
  }

  @Test
  @DisplayName("Malformed JSON")
  void malformedJson() {
    for (String json : new String[] {"{\"password\": \"s3cret\"", "{\"a\": s3cret}", "\"s3cret\" \"x\"", "",
        "[".repeat(5000) + "\"s3cret\""}) {
      CapturingLogs.MESSAGES.clear();

      Masked masked = policy.maskJson(Section.PAYLOAD, json);

      assertEquals("[REDACTED]", masked.value());
      assertEquals(List.of("payload"), masked.paths());
      assertEquals(1, CapturingLogs.MESSAGES.size());
      assertFalse(CapturingLogs.MESSAGES.get(0).contains("s3cret"), CapturingLogs.MESSAGES.get(0));
    }
  }

  @Test
  @DisplayName("Unsupported type")
  void unsupportedType() {
    Masked masked = policy.mask(Section.CONTENT, map("when", new Object(), "bytes", new byte[] {1},
        "set", Set.of("a"), "keys", Map.of(1, "x"), "to", "a@example.com", "ok", "fine"));

    assertEquals(map("when", "[REDACTED]", "bytes", "[REDACTED]", "set", "[REDACTED]", "keys", "[REDACTED]",
        "to", "[REDACTED]", "ok", "fine"), masked.value());
    assertEquals(List.of("content.when", "content.bytes", "content.set", "content.keys", "content.to"),
        masked.paths());
  }

  @Test
  void aStructureThatContainsItselfOrIsTooDeepFailsClosed() {
    Map<String, Object> self = new LinkedHashMap<>();
    self.put("self", self);
    Object deep = "x";
    for (int i = 0; i < 5000; i++) {
      deep = List.of(deep);
    }

    assertEquals(map("self", "[REDACTED]"), policy.mask(Section.CONTENT, self).value());
    assertTrue(String.valueOf(policy.mask(Section.CONTENT, deep).value()).contains("[REDACTED]"));
  }

  @Test
  void aValueThatThrowsIsRedactedAndTheRestIsMasked() {
    Map<String, Object> broken = new AbstractMap<>() {
      @Override
      public Set<Map.Entry<String, Object>> entrySet() {
        throw new IllegalStateException("s3cret");
      }
    };
    CapturingLogs.MESSAGES.clear();

    Masked masked = policy.mask(Section.CONTENT, map("broken", broken, "ok", "fine"));

    assertEquals(map("broken", "[REDACTED]", "ok", "fine"), masked.value());
    assertEquals(List.of("content.broken"), masked.paths());
    assertFalse(String.join(" ", CapturingLogs.MESSAGES).contains("s3cret"));
    assertTrue(CapturingLogs.MESSAGES.get(0).contains("content.broken"));
  }

  @Test
  @DisplayName("Complete on return")
  void completeOnReturnOnTheCallersThread() {
    List<Thread> readers = new ArrayList<>();
    Map<String, Object> input = new AbstractMap<>() {
      @Override
      public Set<Map.Entry<String, Object>> entrySet() {
        readers.add(Thread.currentThread());
        return Map.<String, Object>of("to", "a@example.com").entrySet();
      }
    };

    Masked masked = policy.mask(Section.CONTENT, input);

    assertEquals(map("to", "[REDACTED]"), masked.value());
    assertFalse(readers.isEmpty());
    assertTrue(readers.stream().allMatch(Thread.currentThread()::equals));
  }

  @Test
  @DisplayName("Input after masking")
  void inputAfterMasking() {
    List<Object> list = new ArrayList<>(List.of("a@example.com"));
    Map<String, Object> customer = map("password", "s3cret", "mails", list);
    Map<String, Object> input = map("customer", customer);

    policy.mask(Section.CONTENT, input);
    policy.maskAttributes(input);

    assertEquals(map("customer", map("password", "s3cret", "mails", List.of("a@example.com"))), input);
  }

  @Test
  @DisplayName("Concurrent calls")
  void concurrentCalls() throws InterruptedException, ExecutionException {
    ExecutorService threads = Executors.newFixedThreadPool(8);
    try {
      List<Callable<Boolean>> calls = new ArrayList<>();
      for (int i = 0; i < 400; i++) {
        String id = "order" + i;
        calls.add(() -> {
          Masked masked = policy.mask(Section.CONTENT, map(id, id, "mail_" + id, id + "@example.com"));
          return masked.value().equals(map(id, id, "mail_" + id, "[REDACTED]"))
              && masked.paths().equals(List.of("content.mail_" + id));
        });
      }
      for (Future<Boolean> result : threads.invokeAll(calls)) {
        assertTrue(result.get());
      }
    } finally {
      threads.shutdownNow();
    }
  }

  @Test
  @DisplayName("Unreadable attributes")
  @SuppressWarnings({"unchecked", "rawtypes"})
  void attributesThatCannotBeReadNeverThrow() {
    Map<String, Object> broken = new java.util.AbstractMap<>() {
      @Override
      public java.util.Set<java.util.Map.Entry<String, Object>> entrySet() {
        throw new IllegalStateException("boom 4111111111111111");
      }
    };
    CapturingLogs.MESSAGES.clear();

    assertEquals("[REDACTED]", policy.maskAttributes(broken).value());
    assertEquals("[REDACTED]", policy.maskAttributes(null).value());
    assertFalse(String.join(" ", CapturingLogs.MESSAGES).contains("4111111111111111"));

    java.util.Map raw = new java.util.LinkedHashMap();
    raw.put(42, "x");
    raw.put("ok", "fine");
    assertEquals(java.util.Map.of("ok", "fine"), policy.maskAttributes(raw).value());
  }

  @Test
  void jsonOverTheParserLimitsIsRedactedWhole() {
    String number = "1".repeat(1006);

    Masked masked = policy.maskJson(Section.CONTENT, "{\"ok\":\"fine\",\"n\":" + number + "}");

    assertEquals("[REDACTED]", masked.value());
    assertEquals(java.util.List.of("content"), masked.paths());
  }
}
