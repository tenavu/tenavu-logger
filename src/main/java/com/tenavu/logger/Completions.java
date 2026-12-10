/*
 * Work done when an intercepted processor completes, without changing how it completes. Why: the
 * stage whenComplete returns fails with a CompletionException around the processor's error, and the
 * runtime (CE 4.9.0) then loses the response an error without a type of its own carries (an HTTP 409
 * or 422, MULE:UNKNOWN), which the application's error handler needs. The returned future completes
 * after the work, with the processor's own result or throwable.
 */
package com.tenavu.logger;

import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;

final class Completions {

  private Completions() {
  }

  /** {@code work} must not throw; should it, the processor's result or error still goes on. */
  static <T> CompletableFuture<T> after(CompletableFuture<T> proceeding, BiConsumer<? super T, Throwable> work) {
    CompletableFuture<T> done = new CompletableFuture<>();
    proceeding.whenComplete((result, thrown) -> {
      try {
        work.accept(result, thrown);
      } finally {
        if (thrown == null) {
          done.complete(result);
        } else {
          done.completeExceptionally(thrown);
        }
      }
    });
    return done;
  }
}
