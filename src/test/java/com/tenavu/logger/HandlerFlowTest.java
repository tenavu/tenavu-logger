package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

/** The error handed to a scope in a global handler is released however the scope ends. */
class HandlerFlowTest {

  private final Warnings warnings = Shared.warnings(java.util.concurrent.ConcurrentHashMap.newKeySet(), "test");

  @Test
  void heldWhileTheScopeRunsAndReleasedWhenItEnds() {
    for (boolean failed : new boolean[] {false, true}) {
      CompletableFuture<String> running = new CompletableFuture<>();
      HandlerFlow.handing("one", "error", () -> running);
      assertEquals("error", HandlerFlow.handed("one", warnings));
      if (failed) {
        running.completeExceptionally(new IllegalStateException());
      } else {
        running.complete("done");
      }
      assertNull(HandlerFlow.handed("one", warnings));
    }
  }

  @Test
  void releasedWhenStartingTheScopeThrows() {
    assertThrows(IllegalStateException.class, () -> HandlerFlow.handing("two", "error", () -> {
      throw new IllegalStateException();
    }));
    assertNull(HandlerFlow.handed("two", warnings));
  }
}
