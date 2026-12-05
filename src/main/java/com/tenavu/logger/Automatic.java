/*
 * The properties that turn the automatic events on and narrow them (contract section 1,
 * "Automatic events", "Properties"). Why: plain Java, so a wrong value is tested without a
 * runtime. What can go wrong: a wrong value throws IllegalArgumentException naming the property,
 * which fails the deployment; the message never repeats the value. With both switches off
 * nothing else is read.
 */
package com.tenavu.logger;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** The parsed properties; {@code connectors} is the ones whose calls are traced. */
record Automatic(boolean flows, boolean calls, Set<String> exclude, Set<String> connectors) {

  static final String FLOWS = "tenavu.trace.flows.enabled";
  static final String CALLS = "tenavu.trace.calls.enabled";
  static final String EXCLUDE = "tenavu.trace.flows.exclude";
  static final String CONNECTORS = "tenavu.trace.calls.connectors";
  /** Followed by the name of a connector configuration. */
  static final String PEERS = "tenavu.trace.peers.";

  static final Automatic OFF = new Automatic(false, false, Set.of(), Set.of());

  boolean on() {
    return flows || calls;
  }

  static Automatic of(Function<String, Optional<String>> property) {
    boolean flows = enabled(FLOWS, property);
    boolean calls = enabled(CALLS, property);
    if (!flows && !calls) {
      return OFF;
    }
    Set<String> connectors = list(property.apply(CONNECTORS).orElse(""));
    if (!AutomaticEvents.CONNECTORS.containsAll(connectors)) {
      throw new IllegalArgumentException(
          CONNECTORS + " lists only " + String.join(", ", AutomaticEvents.CONNECTORS));
    }
    return new Automatic(flows, calls, list(property.apply(EXCLUDE).orElse("")),
        connectors.isEmpty() ? Set.copyOf(AutomaticEvents.CONNECTORS) : connectors);
  }

  /** Compared exactly, case and spaces included; absent or empty is false. */
  private static boolean enabled(String name, Function<String, Optional<String>> property) {
    String value = property.apply(name).orElse("");
    if (!value.isEmpty() && !value.equals("true") && !value.equals("false")) {
      throw new IllegalArgumentException(name + " must be true or false");
    }
    return value.equals("true");
  }

  /** Separated by commas, the spaces around each removed, empty entries ignored. */
  private static Set<String> list(String value) {
    Set<String> entries = new LinkedHashSet<>();
    for (String entry : value.split(",")) {
      if (!entry.isBlank()) {
        entries.add(entry.strip());
      }
    }
    return entries;
  }
}
