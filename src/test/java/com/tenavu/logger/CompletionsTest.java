package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

class CompletionsTest {

  @Test
  void theThrowableGoesOnAsItIs() {
    CompletableFuture<String> proceeding = new CompletableFuture<>();
    List<String> order = new ArrayList<>();
    CompletableFuture<String> done = Completions.after(proceeding, (result, thrown) -> order.add("work"));
    AtomicReference<Throwable> seen = new AtomicReference<>();
    done.whenComplete((result, thrown) -> {
      order.add("next");
      seen.set(thrown);
    });
    IllegalStateException failure = new IllegalStateException("refused");
    proceeding.completeExceptionally(failure);
    assertSame(failure, seen.get());
    assertEquals(List.of("work", "next"), order);
  }

  @Test
  void theResultGoesOn() {
    assertEquals("ok", Completions.after(CompletableFuture.completedFuture("ok"), (result, thrown) -> { }).join());
  }
}
