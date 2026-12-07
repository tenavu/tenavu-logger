/*
 * One call of the log operation, without a runtime: what the operation hands the trace point,
 * the event built from it and its validation against the pinned schema. Why: the trace point
 * tests state only what differs from the default.
 */
package com.tenavu.logger;

import com.fasterxml.jackson.databind.JsonNode;

import com.tenavu.logger.internal.policy.DataPolicy;

import java.net.URL;
import java.net.URLClassLoader;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Function;

final class Trace {

  static final DataPolicy POLICY =
      DataPolicy.load(new URLClassLoader(new URL[0], null), name -> Optional.empty());
  static final List<String> DEFAULT_HEADERS = List.of("content-type", "accept", "user-agent", "x-correlation-id");

  final List<String> warnings = new ArrayList<>();
  final ContextReader reader = new ContextReader();
  String tracePoint;
  Severity severity = Severity.INFO;
  Object messageAttributes;
  TracePointFields.Held payload = TracePointFields.Held.NONE;
  Object error;
  Object status;
  Long duration;
  Triggers.Source source;
  List<String> headers = DEFAULT_HEADERS;
  Function<String, TracePointFields.Place> places = path -> null;
  String outcome;
  String category;
  Map<String, Object> attributes;
  ContentReader.Source problem;
  Object failedStatuses;
  ContentReader.Source payloadValue;
  boolean payloadEnabled;
  String line;
  LogEvent.Built built;

  Trace(String tracePoint) {
    this.tracePoint = tracePoint;
  }

  Trace at(Severity level) {
    this.severity = level;
    return this;
  }

  Trace held(long bytes, String mediaType) {
    this.payload = new TracePointFields.Held(OptionalLong.of(bytes), mediaType);
    return this;
  }

  /** Builds the event as the operation does and checks it against the schema. */
  JsonNode run() {
    Warnings sink = (field, rule, message) -> warnings.add(field + "|" + rule + "|" + message);
    Problem body = Problem.of(tracePoint, problem, sink);
    Severity written = body == null ? severity : body.severity(severity);
    TracePointFields.Derived derived = new TracePointFields(reader).derive(
        new TracePointFields.Inputs(tracePoint, written, messageAttributes, payload, error, status, duration,
            source, headers, places, category, outcome, failedStatuses, body), sink);
    LogEvent.Context context = new LogEvent.Context("orders-api", "1.2.3", "test", "correlation-1",
        "orders-flow", payloadEnabled);
    LogEvent.Fields fields = new LogEvent.Fields("synthetic message", null, tracePoint, null, outcome, null,
        payloadValue, attributes, null, derived);
    built = new LogEvent(POLICY, sink).build(context, written, fields, Instant.parse("2026-12-03T10:15:30Z"));
    line = built.json();
    return EventSchema.valid(line);
  }
}
