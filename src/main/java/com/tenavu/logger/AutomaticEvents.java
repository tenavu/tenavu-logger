/*
 * Which operations are calls or publishes, and the kind of a flow's start and end by its source
 * (contract section 1, "Automatic events"). Why: one place holds the contract's table, tested
 * against its vectors.
 */
package com.tenavu.logger;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** The contract's tables. */
final class AutomaticEvents {

  /** The connector prefixes of the table, in its order. */
  static final List<String> CONNECTORS =
      List.of("http", "wsc", "db", "jms", "vm", "anypoint-mq", "sftp", "file");

  private static final Set<String> FILES =
      Set.of("read", "write", "list", "copy", "move", "delete", "rename", "create-directory");
  private static final Set<String> QUEUES = Set.of("publish-consume", "consume");
  /** The operations with client.start and client.end, by connector. */
  private static final Map<String, Set<String>> CALLS = Map.of(
      "http", Set.of("request"),
      "wsc", Set.of("consume"),
      "db", Set.of("select", "query-single", "insert", "update", "delete", "stored-procedure", "bulk-insert",
          "bulk-update", "bulk-delete", "execute-ddl", "execute-script"),
      "jms", QUEUES,
      "vm", QUEUES,
      "anypoint-mq", Set.of("consume"),
      "sftp", FILES,
      "file", FILES);
  /** The operations that send something, with the parameter that holds it. */
  private static final Map<String, String> SENT = Map.of(
      "http:request", "body",
      "wsc:consume", "body",
      "jms:publish", "body",
      "jms:publish-consume", "body",
      "anypoint-mq:publish", "body",
      "vm:publish", "content",
      "vm:publish-consume", "content",
      "file:write", "content",
      "sftp:write", "content");
  /** The connectors whose publish is a producer.send. */
  private static final Set<String> PUBLISHERS = Set.of("jms", "vm", "anypoint-mq");

  private AutomaticEvents() {
  }

  /** The trace points of one execution of the operation; none for what is not in the table. */
  static List<String> points(String connector, String operation) {
    if (isPublish(connector, operation)) {
      return List.of(TracePoints.PRODUCER_SEND);
    }
    return CALLS.getOrDefault(connector, Set.of()).contains(operation)
        ? List.of(TracePoints.CLIENT_START, TracePoints.CLIENT_END)
        : List.of();
  }

  /** The parameter that holds what the operation sends; null for one that sends no payload. */
  static String sent(String connector, String operation) {
    return SENT.get(connector + ':' + operation);
  }

  /**
   * Whether the payload may be on the extra line of the automatic client.start of the operation
   * (contract section 1, "Debug session"): only when its sending parameter is, as the configuration
   * gives it, the literal expression {@code #[payload]}. {@code written} is null for a parameter left
   * unset, which never counts, whatever its default.
   */
  static boolean sendsPayload(String connector, String operation, Object written) {
    return !isPublish(connector, operation) && sent(connector, operation) != null
        && "#[payload]".equals(written);
  }

  static boolean isPublish(String connector, String operation) {
    return PUBLISHERS.contains(connector) && "publish".equals(operation);
  }

  /** server.* only for an HTTP listener, consumer.* for any other source. */
  static String start(String namespace, String source) {
    return isHttpListener(namespace, source) ? TracePoints.SERVER_START : TracePoints.CONSUMER_START;
  }

  static String end(String namespace, String source) {
    return isHttpListener(namespace, source) ? TracePoints.SERVER_END : TracePoints.CONSUMER_END;
  }

  private static boolean isHttpListener(String namespace, String source) {
    return "http".equals(namespace) && "listener".equals(source);
  }
}
