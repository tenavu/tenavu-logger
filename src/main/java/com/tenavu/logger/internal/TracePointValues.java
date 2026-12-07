/*
 * The trace points the log operations write by hand; client.start, client.end and producer.send are the scope's.
 * Why: the editor lists the values instead of the developer guessing them, and the parameter stays
 * a string, so the XML keeps the contract's text. What can go wrong: nothing; the list is fixed.
 */
package com.tenavu.logger.internal;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.mule.runtime.api.value.Value;
import org.mule.runtime.extension.api.values.ValueBuilder;
import org.mule.runtime.extension.api.values.ValueProvider;

/** The trace points the log operations write by hand; client.start, client.end and producer.send are the scope's. */
public class TracePointValues implements ValueProvider {

  /** The values, in the order the editor shows them. */
  public static final List<String> VALUES = List.of("server.start", "server.end", "consumer.start", "consumer.end", "internal", "error");

  @Override
  public Set<Value> resolve() {
    Set<Value> values = new LinkedHashSet<>();
    VALUES.forEach(value -> values.add(ValueBuilder.newValue(value).build()));
    return values;
  }
}
