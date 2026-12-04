/*
 * What started a flow, from the XML name of its source (design.md, "Context through
 * parameters"). Why: plain Java, so the table is tested without a runtime.
 */
package com.tenavu.logger;

import java.util.Set;

/** The {@code tenavu.trigger} and {@code messaging.system.name} of a source. */
final class Triggers {

  /** {@code system} is null unless the source is a messaging one. */
  record Source(String trigger, String system) {
  }

  static final Source OTHER = new Source("other", null);

  private static final Set<String> MESSAGING = Set.of("jms", "anypoint-mq", "amqp", "vm", "kafka", "ibm-mq");
  private static final Set<String> FILE = Set.of("file", "sftp", "ftp");

  private Triggers() {
  }

  /** The source whose element is {@code namespace:name} ({@code mule:scheduler} for the core one). */
  static Source of(String namespace, String name) {
    if ("scheduler".equals(name) && (namespace == null || namespace.equals("mule") || namespace.isEmpty())) {
      return new Source("timer", null);
    }
    if (namespace == null) {
      return OTHER;
    }
    if (MESSAGING.contains(namespace)) {
      return new Source("messaging", namespace);
    }
    if (namespace.equals("email")) {
      return new Source("email", null);
    }
    return FILE.contains(namespace) ? new Source("file", null) : OTHER;
  }
}
