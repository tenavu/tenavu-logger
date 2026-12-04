/*
 * The trace points of contract section 1. Why: one place says which values exist and which
 * of them only the log-request scope may write.
 */
package com.tenavu.logger;

import java.util.Set;

/** The nine values of {@code tenavu.trace_point}. */
final class TracePoints {

  static final String SERVER_START = "server.start";
  static final String SERVER_END = "server.end";
  static final String CONSUMER_START = "consumer.start";
  static final String CONSUMER_END = "consumer.end";
  static final String CLIENT_START = "client.start";
  static final String CLIENT_END = "client.end";
  static final String PRODUCER_SEND = "producer.send";
  static final String INTERNAL = "internal";
  static final String ERROR = "error";

  static final Set<String> ALL = Set.of(SERVER_START, SERVER_END, CONSUMER_START, CONSUMER_END,
      CLIENT_START, CLIENT_END, PRODUCER_SEND, INTERNAL, ERROR);

  private TracePoints() {
  }

  /** The points of an outbound call, which only the scope writes. */
  static boolean isCall(String tracePoint) {
    return CLIENT_START.equals(tracePoint) || CLIENT_END.equals(tracePoint) || PRODUCER_SEND.equals(tracePoint);
  }

  /** The points of a flow, which may carry the message payload at DEBUG. */
  static boolean isFlow(String tracePoint) {
    return SERVER_START.equals(tracePoint) || SERVER_END.equals(tracePoint)
        || CONSUMER_START.equals(tracePoint) || CONSUMER_END.equals(tracePoint);
  }

  static boolean startsFlow(String tracePoint) {
    return SERVER_START.equals(tracePoint) || CONSUMER_START.equals(tracePoint);
  }

  static boolean endsFlow(String tracePoint) {
    return SERVER_END.equals(tracePoint) || CONSUMER_END.equals(tracePoint);
  }
}
