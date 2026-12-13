/*
 * What a deployment does before the first event: the code of the events runs once, with state of its
 * own, and nothing of it can be seen or can stop the application.
 */
package com.tenavu.logger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tenavu.logger.internal.policy.CapturingLogs;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PreparationTest {

  @Test
  @DisplayName("It builds the start, an event, a call and the end with its summary")
  void buildsTheEvents() {
    List<String> lines = Preparation.events();
    assertEquals(5, lines.size());
    List<String> points = List.of("server.start", "internal", "client.start", "client.end", "server.end");
    for (int i = 0; i < points.size(); i++) {
      assertTrue(lines.get(i).contains("\"tenavu.trace_point\":\"" + points.get(i) + "\""), lines.get(i));
      // An event that could not be built has this body.
      assertTrue(!lines.get(i).contains("\"body\":\"[REDACTED]\""), lines.get(i));
      assertTrue(lines.get(i).contains("\"tenavu.business.key\":\"PREPARE-1\""), lines.get(i));
    }
    assertTrue(lines.get(4).contains("\"tenavu.summary\":{"), lines.get(4));
    assertTrue(lines.get(4).contains("\"calls\":["), lines.get(4));
  }

  @Test
  @DisplayName("It leaves nothing in what the application shares")
  void leavesNothing() {
    int starts = Shared.STARTS.size();
    int done = Shared.STARTS.done();
    int keys = Shared.KEYS.size();
    int ended = Shared.KEYS.endedSize();
    int executions = Shared.EXECUTIONS.size();
    Preparation.run();
    assertEquals(starts, Shared.STARTS.size());
    assertEquals(done, Shared.STARTS.done());
    assertEquals(keys, Shared.KEYS.size());
    assertEquals(ended, Shared.KEYS.endedSize());
    assertEquals(executions, Shared.EXECUTIONS.size());
  }

  @Test
  @DisplayName("A failure while preparing is one warning, also when the logging fails, and not a failed deployment")
  void neverFails() {
    for (Throwable failure : new Throwable[] {new IllegalStateException("boom"), new NoClassDefFoundError("boom")}) {
      CapturingLogs.messages().clear();
      Preparation.run(() -> {
        if (failure instanceof Error error) {
          throw error;
        }
        throw (RuntimeException) failure;
      });
      assertEquals(List.of("WARN tenavu-logger: events are still written, the first one may take longer: "
          + "preparing for it failed (" + failure.getClass().getName() + ")"), CapturingLogs.messages());
    }
    CapturingLogs.failing(true);
    try {
      assertDoesNotThrow(() -> Preparation.run());
    } finally {
      CapturingLogs.failing(false);
    }
  }

  @Test
  @DisplayName("A failure the event code survives is not hidden")
  void hidesNoFailure() {
    assertThrows(IllegalStateException.class, () -> Preparation.STOPS.warn("event", "failed", "boom"));
  }
}
