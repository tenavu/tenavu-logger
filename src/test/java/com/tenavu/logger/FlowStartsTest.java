/*
 * The map of flow starts. Each test is named after a scenario of the trace-point-context spec.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FlowStartsTest {

  private static final long MS = 1_000_000L;

  private final AtomicLong now = new AtomicLong();
  private final List<String> warnings = new CopyOnWriteArrayList<>();
  private final Warnings sink = (field, rule, message) -> warnings.add(field + "|" + rule);
  private final FlowStarts starts = new FlowStarts(now::get);

  @Test
  @DisplayName("Measured flow")
  void measuredFlow() {
    starts.start("e-1", sink);
    now.addAndGet(250 * MS + 999);
    assertEquals(250L, starts.end("e-1"));
    assertEquals(0, starts.size());
  }

  @Test
  @DisplayName("Measured flow: a flow reached by flow-ref runs under a child id of the caller's event")
  void childEventId() {
    starts.start("uuid_6869009_57843060", sink);
    now.addAndGet(200 * MS);
    assertEquals(200L, starts.end("uuid_6869009_57843060_62091706"));
    assertEquals(0, starts.size());
    // Another request whose id only begins the same way is not an ancestor.
    starts.start("uuid_6869009_57843060", sink);
    assertNull(starts.end("uuid_6869009_5784306"));
    assertNull(starts.end("uuid_6869009_x"));
    assertEquals(1, starts.size());
  }

  @Test
  @DisplayName("End without start")
  void endWithoutStart() {
    assertNull(starts.end("e-1"));
    assertNull(starts.end(null));
    assertTrue(warnings.isEmpty());
  }

  @Test
  @DisplayName("Second start")
  void secondStart() {
    starts.start("e-1", sink);
    now.addAndGet(200 * MS);
    starts.start("e-1", sink);
    now.addAndGet(5 * MS);
    assertEquals(5L, starts.end("e-1"));
    assertEquals(0, starts.size());
  }

  @Test
  @DisplayName("Full map")
  void fullMap() {
    for (int i = 0; i < FlowStarts.LIMIT + 2; i++) {
      now.addAndGet(MS);
      starts.start("e-" + i, sink);
    }
    assertEquals(FlowStarts.LIMIT, starts.size());
    assertNull(starts.end("e-0"));
    assertNull(starts.end("e-1"));
    assertEquals(FlowStarts.LIMIT - 2L + 1, starts.end("e-2"));
    assertEquals(List.of("tracePoint|starts-full"), warnings);
  }

  @Test
  @DisplayName("Overlapping requests")
  void overlappingRequests() throws InterruptedException {
    // A slow and a fast request on two threads: each end carries its own duration.
    FlowStarts real = new FlowStarts(System::nanoTime);
    List<Long> durations = new ArrayList<>();
    CountDownLatch slowStarted = new CountDownLatch(1);
    CountDownLatch fastDone = new CountDownLatch(1);
    Thread slow = new Thread(() -> {
      real.start("slow", sink);
      slowStarted.countDown();
      try {
        fastDone.await();
        Thread.sleep(150);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      synchronized (durations) {
        durations.add(real.end("slow"));
      }
    });
    Thread fast = new Thread(() -> {
      try {
        slowStarted.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      real.start("fast", sink);
      Long fastDuration = real.end("fast");
      synchronized (durations) {
        durations.add(fastDuration);
      }
      fastDone.countDown();
    });
    slow.start();
    fast.start();
    slow.join();
    fast.join();
    assertEquals(2, durations.size());
    assertTrue(durations.get(0) < 150, durations.toString());
    assertTrue(durations.get(1) >= 150, durations.toString());
    assertEquals(0, real.size());
  }
}
