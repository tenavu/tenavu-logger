package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mule.sdk.api.runtime.source.DistributedTraceContextManager;

class TraceContextTest {

  private static final String TRACE = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String SPAN = "00f067aa0ba902b7";

  @Test
  @DisplayName("Not a traceparent: no id from a value that is not a valid version 00 one")
  void notATraceparent() {
    for (String value : new String[] {"", "00-0000-00", "00-" + "0".repeat(32) + "-" + SPAN + "-01",
        "00-" + TRACE + "-" + "0".repeat(16) + "-01", "01-" + TRACE + "-" + SPAN + "-01",
        "00-" + TRACE.toUpperCase() + "-" + SPAN + "-01", "00-" + TRACE + "-" + SPAN + "-01-more"}) {
      assertEquals(TraceContext.NONE, TraceContext.parse(value), value);
    }
  }

  @Test
  @DisplayName("Not a traceparent: a read that throws gives no id")
  void aReadThatThrows() {
    assertEquals(TraceContext.NONE, TraceContext.of(runtime(null)));
  }

  @Test
  @DisplayName("No traceparent: nothing from an empty context or none")
  void noTraceparent() {
    assertEquals(TraceContext.NONE, TraceContext.of(null));
    assertEquals(TraceContext.NONE, TraceContext.of(runtime(Map.of())));
  }

  @Test
  @DisplayName("Inside a trace, sampled or not: the two ids")
  void theTwoIds() {
    for (String flags : new String[] {"01", "00"}) {
      assertEquals(new TraceContext(TRACE, SPAN),
          TraceContext.of(runtime(Map.of("traceparent", "00-" + TRACE + "-" + SPAN + "-" + flags))));
    }
  }

  /** A manager that gives the map, or throws when it is null. */
  private static DistributedTraceContextManager runtime(Map<String, String> context) {
    return (DistributedTraceContextManager) java.lang.reflect.Proxy.newProxyInstance(
        TraceContextTest.class.getClassLoader(), new Class<?>[] {DistributedTraceContextManager.class},
        (proxy, method, arguments) -> {
          if (context == null) {
            throw new IllegalStateException("no tracing");
          }
          return context;
        });
  }
}
