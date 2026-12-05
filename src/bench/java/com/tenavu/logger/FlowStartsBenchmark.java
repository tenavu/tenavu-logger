/*
 * What the starts and the summaries kept beside them cost, on one thread and on several that share
 * the one map of an application (docs/performance.md). Why a class of its own: the map has a lock,
 * so the state is shared between the threads, unlike EventBenchmark's. An execution has one
 * summary, so each pass takes another id; there are far more ids than the ended executions
 * remembered. It runs only under the Maven profile bench. What can go wrong: a pass that records
 * nothing would measure the wrong thing, so it throws.
 */
package com.tenavu.logger;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;

@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
public class FlowStartsBenchmark {

  private static final Warnings WARNINGS = (field, rule, message) -> {
    throw new IllegalStateException("unexpected warning: " + field + " " + rule);
  };

  /** No start at all: an application that logs no start and has automatic flows off. */
  private final FlowStarts empty = new FlowStarts(System::nanoTime);
  /** One start of another execution, so that a look-up cannot be skipped. */
  private final FlowStarts busy = new FlowStarts(System::nanoTime);
  private final FlowStarts shared = new FlowStarts(System::nanoTime);

  /** The ids of one thread, taken in turn. */
  @State(Scope.Thread)
  public static class Ids {
    private final String[] ids = new String[4096];
    private int next;

    @Setup
    public void setup() {
      for (int i = 0; i < ids.length; i++) {
        ids[i] = UUID.randomUUID().toString();
      }
    }

    String next() {
      next = (next + 1) % ids.length;
      return ids[next];
    }
  }

  @Setup
  public void setup() {
    busy.start("another", WARNINGS);
  }

  /** A stage when no start is held. */
  @Benchmark
  public void stageNoStartHeld(Ids ids) {
    empty.stage(ids.next(), "received", WARNINGS);
  }

  @Benchmark
  @Threads(8)
  public void stageNoStartHeldOn8Threads(Ids ids) {
    empty.stage(ids.next(), "received", WARNINGS);
  }

  /** A stage of an execution with no start, while another's is held: the lock and the look-up. */
  @Benchmark
  public void stageNoStartOfItsOwn(Ids ids) {
    busy.stage(ids.next(), "received", WARNINGS);
  }

  @Benchmark
  @Threads(8)
  public void stageNoStartOfItsOwnOn8Threads(Ids ids) {
    busy.stage(ids.next(), "received", WARNINGS);
  }

  /** The start and the take of a flow's duration alone. */
  @Benchmark
  public FlowStarts.Ended recordNothing(Ids ids) {
    String id = ids.next();
    shared.start(id, WARNINGS);
    return shared.take(id);
  }

  @Benchmark
  @Threads(8)
  public FlowStarts.Ended recordNothingOn8Threads(Ids ids) {
    return recordNothing(ids);
  }

  /** What an execution pays to hold its summary: a start, 3 stages, 3 calls and the end's take. */
  @Benchmark
  public FlowStarts.Ended recordSummary(Ids ids) {
    String id = ids.next();
    shared.start(id, WARNINGS);
    for (int i = 0; i < 3; i++) {
      shared.stage(id, i % 2 == 0 ? "card_authorisation" : "payment_received", WARNINGS);
      shared.call(id, Summary.entry(EventBenchmark.CALL, 12L, null), WARNINGS);
    }
    FlowStarts.Ended ended = shared.take(id);
    if (!ended.carries() || ended.summary().size() != 6) {
      throw new IllegalStateException("nothing was recorded");
    }
    return ended;
  }

  @Benchmark
  @Threads(8)
  public FlowStarts.Ended recordSummaryOn8Threads(Ids ids) {
    return recordSummary(ids);
  }
}
