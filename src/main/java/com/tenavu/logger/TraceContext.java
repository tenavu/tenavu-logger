package com.tenavu.logger;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.mule.sdk.api.runtime.source.DistributedTraceContextManager;

/**
 * The trace and span of an event (contract §1, {@code trace_id} and {@code span_id}), from the W3C
 * {@code traceparent} the runtime gives an operation. Never made up: anything else gives
 * {@link #NONE}.
 */
record TraceContext(String traceId, String spanId) {

  static final TraceContext NONE = new TraceContext(null, null);

  /** Version 00 only, and neither id all zeros. The flags are not read: unsampled ids count. */
  private static final Pattern TRACEPARENT =
      Pattern.compile("00-(?!0{32})([0-9a-f]{32})-(?!0{16})([0-9a-f]{16})-[0-9a-f]{2}");

  static TraceContext of(DistributedTraceContextManager runtime) {
    if (runtime == null) {
      return NONE;
    }
    try {
      Map<String, String> context = runtime.getRemoteTraceContextMap();
      return context == null ? NONE : parse(context.get("traceparent"));
    } catch (RuntimeException | LinkageError e) {
      // Logging never fails the flow: the event is written without the ids.
      return NONE;
    }
  }

  static TraceContext parse(String traceparent) {
    if (traceparent == null) {
      return NONE;
    }
    Matcher matcher = TRACEPARENT.matcher(traceparent);
    return matcher.matches() ? new TraceContext(matcher.group(1), matcher.group(2)) : NONE;
  }
}
