/*
 * The heap the summaries hold at their bound of 20,000 stages and calls (docs/performance.md).
 * Why a program of its own: it is a size, not a time. It fills FlowStarts up to the bound and
 * reads the used heap after a collection, less the same executions with their starts alone. Every
 * string is its own object, so the figure is an upper one: in an application the paths and names
 * mostly come from the configuration and are shared. It runs only under the Maven profile bench.
 * What can go wrong: the used heap after System.gc() is an estimate, not an exact size.
 */
package com.tenavu.logger;

import java.lang.management.ManagementFactory;
import java.util.LinkedHashMap;
import java.util.Map;

/** Prints the lines that start with MEMORY. */
public final class SummaryMemory {

  private static final Warnings WARNINGS = (field, rule, message) -> {
    throw new IllegalStateException("unexpected warning: " + field + " " + rule);
  };

  private SummaryMemory() {
  }

  public static void main(String[] args) throws InterruptedException {
    // Short names and paths, as in the contract's example; then every string at its limit.
    measure("typical values", 12, 24, 10, false, 1_000, 10, 10);
    measure("every string at its limit", 64, 256, 256, true, 1_000, 10, 10);
    // As many records as the starts allow, each of two calls.
    measure("typical values, two calls each", 12, 24, 10, false, 10_000, 0, 2);
    measure("every string at its limit, two calls each", 64, 256, 256, true, 10_000, 0, 2);
  }

  private static void measure(String name, int text, int path, int file, boolean failed, int executions, int stages,
      int calls) throws InterruptedException {
    long before = used();
    FlowStarts starts = new FlowStarts(System::nanoTime);
    for (int i = 0; i < executions; i++) {
      starts.start("execution-" + i, WARNINGS);
    }
    long started = used();
    for (int i = 0; i < executions; i++) {
      for (int stage = 0; stage < stages; stage++) {
        starts.stage("execution-" + i, of(text, stage), WARNINGS);
      }
      for (int call = 0; call < calls; call++) {
        starts.call("execution-" + i, entry(text, path, file, failed, call), WARNINGS);
      }
    }
    long full = used();
    System.out.printf("MEMORY %s: %d executions, %d entries held: starts %.1f MB, summaries %.1f MB (%d bytes an entry)%n",
        name, starts.size(), starts.held(), (started - before) / 1e6, (full - started) / 1e6,
        (full - started) / starts.held());
  }

  private static Map<String, Object> entry(int text, int path, int file, boolean failed, int call) {
    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("tenavu.connector", of(4, call));
    fields.put("server.service.name", of(text, call));
    fields.put("http.response.status_code", 200 + call);
    fields.put("tenavu.component.path", of(path, call));
    fields.put("code.file.path", of(file, call));
    fields.put("code.line.number", 1_000 + call);
    return Summary.entry(fields, 1_000L + call, failed ? of(text, call) : null);
  }

  /** A new string of that length. */
  private static String of(int length, int number) {
    StringBuilder text = new StringBuilder(length).append(number).append('-');
    while (text.length() < length) {
      text.append('a');
    }
    return text.substring(0, length);
  }

  private static long used() throws InterruptedException {
    for (int i = 0; i < 5; i++) {
      System.gc();
      Thread.sleep(100);
    }
    return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
  }
}
